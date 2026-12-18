package org.tron.core.actuator.utils;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import com.google.protobuf.ByteString;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.junit.Assert;
import org.junit.BeforeClass;
import org.junit.Test;
import org.junit.function.ThrowingRunnable;
import org.mockito.Mockito;
import org.tron.common.BaseTest;
import org.tron.common.TestConstants;
import org.tron.common.runtime.vm.DataWord;
import org.tron.common.utils.ByteArray;
import org.tron.common.utils.ForkController;
import org.tron.core.Constant;
import org.tron.core.capsule.BytesCapsule;
import org.tron.core.capsule.ProposalCapsule;
import org.tron.core.config.Parameter;
import org.tron.core.config.Parameter.ForkBlockVersionEnum;
import org.tron.core.config.args.Args;
import org.tron.core.consensus.ProposalService;
import org.tron.core.exception.ContractValidateException;
import org.tron.core.store.DynamicPropertiesStore;
import org.tron.core.store.StoreFactory;
import org.tron.core.utils.ProposalUtil;
import org.tron.core.utils.ProposalUtil.ProposalType;
import org.tron.core.vm.PrecompiledContracts;
import org.tron.core.vm.config.ConfigLoader;
import org.tron.protos.Protocol;

@Slf4j(topic = "actuator")
public class ProposalUtilTest extends BaseTest {

  private static final long LONG_VALUE = 100_000_000_000_000_000L;
  private static final String LONG_VALUE_ERROR =
      "Bad chain parameter value, valid range is [0," + LONG_VALUE + "]";

  @Resource
  private DynamicPropertiesStore dynamicPropertiesStore;

  ForkController forkUtils = ForkController.instance();

  /**
   * Init .
   */
  @BeforeClass
  public static void init() {
    Args.setParam(new String[]{"--output-directory", dbPath()}, TestConstants.TEST_CONF);
  }

  @Test
  public void validProposalTypeCheck() throws ContractValidateException {

    Assert.assertFalse(ProposalType.contain(4000));
    Assert.assertFalse(ProposalType.contain(-1));
    Assert.assertTrue(ProposalType.contain(2));

    Assert.assertNull(ProposalType.getEnumOrNull(-2));
    Assert.assertEquals(ProposalType.ALLOW_TVM_SOLIDITY_059, ProposalType.getEnumOrNull(32));

    long finalCode = -1;
    ContractValidateException e = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalType.getEnum(finalCode));
    Assert.assertEquals("Does not support code : " + finalCode, e.getMessage());

    long code = 32;
    Assert.assertEquals(ProposalType.ALLOW_TVM_SOLIDITY_059, ProposalType.getEnum(code));
    Assert.assertEquals(ProposalType.ALLOW_OPTIMIZE_TVM_STORAGE, ProposalType.getEnum(99));
    Assert.assertEquals(ProposalType.ALLOW_STRICT_ECDSA_VALIDATION, ProposalType.getEnum(100));
    Assert.assertEquals(ProposalType.CLOSE_EXCHANGE, ProposalType.getEnum(101));

  }

  @Test
  public void validateCheck() {
    long invalidValue = -1;

    ContractValidateException e1 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ACCOUNT_UPGRADE_COST.getCode(), invalidValue));
    Assert.assertEquals(LONG_VALUE_ERROR, e1.getMessage());

    ContractValidateException e2 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ACCOUNT_UPGRADE_COST.getCode(), LONG_VALUE + 1));
    Assert.assertEquals(LONG_VALUE_ERROR, e2.getMessage());

    ContractValidateException e3 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.CREATE_ACCOUNT_FEE.getCode(), invalidValue));
    Assert.assertEquals(LONG_VALUE_ERROR, e3.getMessage());

    ContractValidateException e4 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.CREATE_ACCOUNT_FEE.getCode(), LONG_VALUE + 1));
    Assert.assertEquals(LONG_VALUE_ERROR, e4.getMessage());

    ContractValidateException e5 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ASSET_ISSUE_FEE.getCode(), invalidValue));
    Assert.assertEquals(LONG_VALUE_ERROR, e5.getMessage());

    ContractValidateException e6 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ASSET_ISSUE_FEE.getCode(), LONG_VALUE + 1));
    Assert.assertEquals(LONG_VALUE_ERROR, e6.getMessage());

    ContractValidateException e7 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.WITNESS_PAY_PER_BLOCK.getCode(), invalidValue));
    Assert.assertEquals(LONG_VALUE_ERROR, e7.getMessage());

    ContractValidateException e8 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.WITNESS_PAY_PER_BLOCK.getCode(), LONG_VALUE + 1));
    Assert.assertEquals(LONG_VALUE_ERROR, e8.getMessage());

    ContractValidateException e9 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.WITNESS_STANDBY_ALLOWANCE.getCode(), invalidValue));
    Assert.assertEquals(LONG_VALUE_ERROR, e9.getMessage());

    ContractValidateException e10 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.WITNESS_STANDBY_ALLOWANCE.getCode(), LONG_VALUE + 1));
    Assert.assertEquals(LONG_VALUE_ERROR, e10.getMessage());

    ContractValidateException e11 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.CREATE_NEW_ACCOUNT_FEE_IN_SYSTEM_CONTRACT.getCode(), invalidValue));
    Assert.assertEquals(LONG_VALUE_ERROR, e11.getMessage());

    ContractValidateException e12 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.CREATE_NEW_ACCOUNT_FEE_IN_SYSTEM_CONTRACT.getCode(), LONG_VALUE + 1));
    Assert.assertEquals(LONG_VALUE_ERROR, e12.getMessage());

    ContractValidateException e13 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.CREATE_NEW_ACCOUNT_BANDWIDTH_RATE.getCode(), invalidValue));
    Assert.assertEquals(LONG_VALUE_ERROR, e13.getMessage());

    ContractValidateException e14 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.CREATE_NEW_ACCOUNT_BANDWIDTH_RATE.getCode(), LONG_VALUE + 1));
    Assert.assertEquals(LONG_VALUE_ERROR, e14.getMessage());

    ContractValidateException e15 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.MAINTENANCE_TIME_INTERVAL.getCode(), 3 * 27 * 1000 - 1));
    Assert.assertEquals(
        "Bad chain parameter value, valid range is [3 * 27 * 1000,24 * 3600 * 1000]",
        e15.getMessage());

    ContractValidateException e16 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.MAINTENANCE_TIME_INTERVAL.getCode(), 24 * 3600 * 1000 + 1));
    Assert.assertEquals(
        "Bad chain parameter value, valid range is [3 * 27 * 1000,24 * 3600 * 1000]",
        e16.getMessage());

    ContractValidateException e17 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_CREATION_OF_CONTRACTS.getCode(), 2));
    Assert.assertEquals(
        "This value[ALLOW_CREATION_OF_CONTRACTS] is only allowed to be 1",
        e17.getMessage());

    dynamicPropertiesStore = dbManager.getDynamicPropertiesStore();
    dynamicPropertiesStore.saveRemoveThePowerOfTheGr(1);
    ContractValidateException e18 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.REMOVE_THE_POWER_OF_THE_GR.getCode(), 2));
    Assert.assertEquals(
        "This value[REMOVE_THE_POWER_OF_THE_GR] is only allowed to be 1",
        e18.getMessage());

    dynamicPropertiesStore.saveRemoveThePowerOfTheGr(-1);
    ContractValidateException e19 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.REMOVE_THE_POWER_OF_THE_GR.getCode(), 1));
    Assert.assertEquals(
        "This proposal has been executed before and is only allowed to be executed once",
        e19.getMessage());

    ContractValidateException e20 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.MAX_CPU_TIME_OF_ONE_TX.getCode(), 9));
    Assert.assertEquals(
        "Bad chain parameter value, valid range is [10,100]", e20.getMessage());

    ContractValidateException e21 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.MAX_CPU_TIME_OF_ONE_TX.getCode(), 101));
    Assert.assertEquals(
        "Bad chain parameter value, valid range is [10,100]", e21.getMessage());

    ContractValidateException e22 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_DELEGATE_RESOURCE.getCode(), 2));
    Assert.assertEquals(
        "This value[ALLOW_DELEGATE_RESOURCE] is only allowed to be 1", e22.getMessage());

    dynamicPropertiesStore.saveAllowSameTokenName(1);
    ContractValidateException e23 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_TVM_TRANSFER_TRC10.getCode(), 2));
    Assert.assertEquals(
        "This value[ALLOW_TVM_TRANSFER_TRC10] is only allowed to be 1", e23.getMessage());

    dynamicPropertiesStore.saveAllowSameTokenName(0);
    ContractValidateException e24 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_TVM_TRANSFER_TRC10.getCode(), 1));
    Assert.assertEquals("[ALLOW_SAME_TOKEN_NAME] proposal must be approved "
        + "before [ALLOW_TVM_TRANSFER_TRC10] can be proposed", e24.getMessage());

    forkUtils.init(dbManager.getChainBaseManager());
    long maintenanceTimeInterval = forkUtils.getManager().getDynamicPropertiesStore()
        .getMaintenanceTimeInterval();
    long hardForkTime =
        ((ForkBlockVersionEnum.VERSION_4_0_1.getHardForkTime() - 1) / maintenanceTimeInterval + 1)
            * maintenanceTimeInterval;
    forkUtils.getManager().getDynamicPropertiesStore()
        .saveLatestBlockHeaderTimestamp(hardForkTime + 1);
    byte[] stats = new byte[27];
    Arrays.fill(stats, (byte) 1);
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_0_1.getValue(), stats);
    ByteString address = ByteString
        .copyFrom(ByteArray.fromHexString("41ec6525979a351a54fa09fea64beb4cce33ffbb7a"));
    List<ByteString> w = new ArrayList<>();
    w.add(address);
    forkUtils.getManager().getWitnessScheduleStore().saveActiveWitnesses(w);
    ContractValidateException e25 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_SHIELDED_TRC20_TRANSACTION
                .getCode(), 2));
    Assert.assertEquals("This value[ALLOW_SHIELDED_TRC20_TRANSACTION] is only allowed"
        + " to be 1 or 0", e25.getMessage());

    hardForkTime =
        ((ForkBlockVersionEnum.VERSION_4_3.getHardForkTime() - 1) / maintenanceTimeInterval + 1)
            * maintenanceTimeInterval;
    forkUtils.getManager().getDynamicPropertiesStore()
        .saveLatestBlockHeaderTimestamp(hardForkTime + 1);
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_3.getValue(), stats);
    ContractValidateException e26 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, ProposalType.FREE_NET_LIMIT
            .getCode(), -1));
    Assert.assertEquals("Bad chain parameter value, valid range is [0,100_000]",
        e26.getMessage());

    ContractValidateException e27 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.TOTAL_NET_LIMIT.getCode(), -1));
    Assert.assertEquals("Bad chain parameter value, valid range is [0, 1_000_000_000_000L]",
        e27.getMessage());

    ContractValidateException e28 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_OLD_REWARD_OPT.getCode(), 2));
    Assert.assertEquals(
        "Bad chain parameter id [ALLOW_OLD_REWARD_OPT]",
        e28.getMessage());
    hardForkTime =
        ((ForkBlockVersionEnum.VERSION_4_7_4.getHardForkTime() - 1) / maintenanceTimeInterval + 1)
            * maintenanceTimeInterval;
    forkUtils.getManager().getDynamicPropertiesStore()
        .saveLatestBlockHeaderTimestamp(hardForkTime + 1);
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_7_4.getValue(), stats);
    ContractValidateException e29 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_OLD_REWARD_OPT.getCode(), 2));
    Assert.assertEquals(
        "This value[ALLOW_OLD_REWARD_OPT] is only allowed to be 1",
        e29.getMessage());
    ContractValidateException e30 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_OLD_REWARD_OPT.getCode(), 1));
    Assert.assertEquals(
        "[ALLOW_NEW_REWARD] or [ALLOW_TVM_VOTE] proposal must be approved "
            + "before [ALLOW_OLD_REWARD_OPT] can be proposed",
        e30.getMessage());
    dynamicPropertiesStore.put("NEW_REWARD_ALGORITHM_EFFECTIVE_CYCLE".getBytes(),
        new BytesCapsule(ByteArray.fromLong(4000)));
    dynamicPropertiesStore.saveAllowOldRewardOpt(1);
    ContractValidateException e31 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_OLD_REWARD_OPT.getCode(), 1));
    Assert.assertEquals(
        "[ALLOW_OLD_REWARD_OPT] has been valid, no need to propose again",
        e31.getMessage());

    ContractValidateException e32 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_STRICT_MATH.getCode(), 2));
    Assert.assertEquals(
        "Bad chain parameter id [ALLOW_STRICT_MATH]",
        e32.getMessage());
    hardForkTime =
        ((ForkBlockVersionEnum.VERSION_4_7_7.getHardForkTime() - 1) / maintenanceTimeInterval + 1)
            * maintenanceTimeInterval;
    forkUtils.getManager().getDynamicPropertiesStore()
        .saveLatestBlockHeaderTimestamp(hardForkTime + 1);
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_7_7.getValue(), stats);
    ContractValidateException e33 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_STRICT_MATH.getCode(), 2));
    Assert.assertEquals(
        "This value[ALLOW_STRICT_MATH] is only allowed to be 1",
        e33.getMessage());
    try {
      ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
          ProposalType.ALLOW_STRICT_MATH.getCode(), 1);
    } catch (ContractValidateException e) {
      Assert.fail(e.getMessage());
    }
    Protocol.Proposal proposal = Protocol.Proposal.newBuilder().putParameters(
        ProposalType.ALLOW_STRICT_MATH.getCode(), 1).build();
    ProposalCapsule proposalCapsule = new ProposalCapsule(proposal);
    ProposalService.process(dbManager, proposalCapsule);
    ContractValidateException e34 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_STRICT_MATH.getCode(), 1));
    Assert.assertEquals(
        "[ALLOW_STRICT_MATH] has been valid, no need to propose again",
        e34.getMessage());

    testEnergyAdjustmentProposal();

    testConsensusLogicOptimizationProposal();

    testAllowTvmCancunProposal();

    testAllowTvmBlobProposal();

    testAllowMarketTransaction();

    testAllowTvmSelfdestructRestrictionProposal();

    testAllowTvmPragueProposal();

    testAllowHardenResourceCalculationProposal();

    testAllowHardenExchangeCalculationProposal();

    testAllowStrictEcdsaValidationProposal();

    // Both proposals share the version-40 gate; restore its pre-activation voting state.
    dynamicPropertiesStore.statsByVersion(ForkBlockVersionEnum.VERSION_4_8_3_PQ1.getValue(),
        new byte[27]);
    testCloseExchangeProposal();
    testAllowOptimizeTvmStorageKeyProposal();

    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.ENERGY_LIMIT.getValue(), stats);
    forkUtils.reset();
  }

  private void testEnergyAdjustmentProposal() {
    // Should fail because cannot pass the fork controller check
    ContractValidateException e1 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_ENERGY_ADJUSTMENT.getCode(), 1));
    Assert.assertEquals(
        "Bad chain parameter id [ALLOW_ENERGY_ADJUSTMENT]",
        e1.getMessage());

    long maintenanceTimeInterval = forkUtils.getManager().getDynamicPropertiesStore()
        .getMaintenanceTimeInterval();

    long hardForkTime =
        ((ForkBlockVersionEnum.VERSION_4_7_5.getHardForkTime() - 1) / maintenanceTimeInterval + 1)
            * maintenanceTimeInterval;
    forkUtils.getManager().getDynamicPropertiesStore()
        .saveLatestBlockHeaderTimestamp(hardForkTime + 1);

    byte[] stats = new byte[27];
    Arrays.fill(stats, (byte) 1);
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_7_5.getValue(), stats);

    // Should fail because the proposal value is invalid
    ContractValidateException e2 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_ENERGY_ADJUSTMENT.getCode(), 2));
    Assert.assertEquals(
        "This value[ALLOW_ENERGY_ADJUSTMENT] is only allowed to be 1",
        e2.getMessage());

    // Should succeed
    try {
      ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
          ProposalType.ALLOW_ENERGY_ADJUSTMENT.getCode(), 1);
    } catch (Throwable t) {
      Assert.fail();
    }

    ProposalCapsule proposalCapsule = new ProposalCapsule(ByteString.empty(), 0);
    Map<Long, Long> parameter = new HashMap<>();
    parameter.put(81L, 1L);
    proposalCapsule.setParameters(parameter);
    ProposalService.process(dbManager, proposalCapsule);

    ContractValidateException e3 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_ENERGY_ADJUSTMENT.getCode(), 1));
    Assert.assertEquals(
        "[ALLOW_ENERGY_ADJUSTMENT] has been valid, no need to propose again",
        e3.getMessage());
  }

  private void testConsensusLogicOptimizationProposal() {
    ContractValidateException e1 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.CONSENSUS_LOGIC_OPTIMIZATION.getCode(), 1));
    Assert.assertEquals(
        "Bad chain parameter id [CONSENSUS_LOGIC_OPTIMIZATION]",
        e1.getMessage());

    long maintenanceTimeInterval = forkUtils.getManager().getDynamicPropertiesStore()
        .getMaintenanceTimeInterval();

    long hardForkTime =
        ((ForkBlockVersionEnum.VERSION_4_8_0.getHardForkTime() - 1) / maintenanceTimeInterval + 1)
        * maintenanceTimeInterval;
    forkUtils.getManager().getDynamicPropertiesStore()
      .saveLatestBlockHeaderTimestamp(hardForkTime + 1);

    byte[] stats = new byte[27];
    Arrays.fill(stats, (byte) 1);
    forkUtils.getManager().getDynamicPropertiesStore()
      .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_0.getValue(), stats);

    // Should fail because the proposal value is invalid
    ContractValidateException e2 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.CONSENSUS_LOGIC_OPTIMIZATION.getCode(), 2));
    Assert.assertEquals(
        "This value[CONSENSUS_LOGIC_OPTIMIZATION] is only allowed to be 1",
        e2.getMessage());

    dynamicPropertiesStore.saveConsensusLogicOptimization(1);
    ContractValidateException e3 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.CONSENSUS_LOGIC_OPTIMIZATION.getCode(), 1));
    Assert.assertEquals(
        "[CONSENSUS_LOGIC_OPTIMIZATION] has been valid, no need to propose again",
        e3.getMessage());

  }

  private void testAllowTvmCancunProposal() {
    byte[] stats = new byte[27];
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_0.getValue(), stats);
    ContractValidateException e1 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_TVM_CANCUN.getCode(), 1));
    Assert.assertEquals(
        "Bad chain parameter id [ALLOW_TVM_CANCUN]",
        e1.getMessage());

    long maintenanceTimeInterval = forkUtils.getManager().getDynamicPropertiesStore()
        .getMaintenanceTimeInterval();

    long hardForkTime =
        ((ForkBlockVersionEnum.VERSION_4_8_0.getHardForkTime() - 1) / maintenanceTimeInterval + 1)
            * maintenanceTimeInterval;
    forkUtils.getManager().getDynamicPropertiesStore()
        .saveLatestBlockHeaderTimestamp(hardForkTime + 1);

    stats = new byte[27];
    Arrays.fill(stats, (byte) 1);
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_0.getValue(), stats);

    // Should fail because the proposal value is invalid
    ContractValidateException e2 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_TVM_CANCUN.getCode(), 2));
    Assert.assertEquals(
        "This value[ALLOW_TVM_CANCUN] is only allowed to be 1",
        e2.getMessage());

    dynamicPropertiesStore.saveAllowTvmCancun(1);
    ContractValidateException e3 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_TVM_CANCUN.getCode(), 1));
    Assert.assertEquals(
        "[ALLOW_TVM_CANCUN] has been valid, no need to propose again",
        e3.getMessage());

  }

  private void testAllowTvmBlobProposal() {
    byte[] stats = new byte[27];
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_0.getValue(), stats);
    ContractValidateException e1 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_TVM_BLOB.getCode(), 1));
    Assert.assertEquals(
        "Bad chain parameter id [ALLOW_TVM_BLOB]",
        e1.getMessage());

    long maintenanceTimeInterval = forkUtils.getManager().getDynamicPropertiesStore()
        .getMaintenanceTimeInterval();

    long hardForkTime =
        ((ForkBlockVersionEnum.VERSION_4_8_0.getHardForkTime() - 1) / maintenanceTimeInterval + 1)
            * maintenanceTimeInterval;
    forkUtils.getManager().getDynamicPropertiesStore()
        .saveLatestBlockHeaderTimestamp(hardForkTime + 1);

    stats = new byte[27];
    Arrays.fill(stats, (byte) 1);
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_0.getValue(), stats);

    // Should fail because the proposal value is invalid
    ContractValidateException e2 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_TVM_BLOB.getCode(), 2));
    Assert.assertEquals(
        "This value[ALLOW_TVM_BLOB] is only allowed to be 1",
        e2.getMessage());

    dynamicPropertiesStore.saveAllowTvmBlob(1);
    ContractValidateException e3 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_TVM_BLOB.getCode(), 1));
    Assert.assertEquals(
        "[ALLOW_TVM_BLOB] has been valid, no need to propose again",
        e3.getMessage());

  }

  private void testAllowTvmSelfdestructRestrictionProposal() {
    byte[] stats = new byte[27];
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_1.getValue(), stats);
    ContractValidateException e1 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_TVM_SELFDESTRUCT_RESTRICTION.getCode(), 1));
    Assert.assertEquals(
        "Bad chain parameter id [ALLOW_TVM_SELFDESTRUCT_RESTRICTION]",
        e1.getMessage());

    long maintenanceTimeInterval = forkUtils.getManager().getDynamicPropertiesStore()
        .getMaintenanceTimeInterval();

    long hardForkTime =
        ((ForkBlockVersionEnum.VERSION_4_8_1.getHardForkTime() - 1) / maintenanceTimeInterval + 1)
            * maintenanceTimeInterval;
    forkUtils.getManager().getDynamicPropertiesStore()
        .saveLatestBlockHeaderTimestamp(hardForkTime + 1);

    stats = new byte[27];
    Arrays.fill(stats, (byte) 1);
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_1.getValue(), stats);

    // Should fail because the proposal value is invalid
    ContractValidateException e2 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_TVM_SELFDESTRUCT_RESTRICTION.getCode(), 2));
    Assert.assertEquals(
        "This value[ALLOW_TVM_SELFDESTRUCT_RESTRICTION] is only allowed to be 1",
        e2.getMessage());

    dynamicPropertiesStore.saveAllowTvmSelfdestructRestriction(1);
    ContractValidateException e3 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_TVM_SELFDESTRUCT_RESTRICTION.getCode(), 1));
    Assert.assertEquals(
        "[ALLOW_TVM_SELFDESTRUCT_RESTRICTION] has been valid, no need to propose again",
        e3.getMessage());
  }

  private void testAllowHardenResourceCalculationProposal() {
    byte[] stats = new byte[27];
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_1.getValue(), stats);
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_2.getValue(), stats);
    ContractValidateException e1 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_HARDEN_RESOURCE_CALCULATION.getCode(), 1));
    Assert.assertEquals(
        "Bad chain parameter id [ALLOW_HARDEN_RESOURCE_CALCULATION]",
        e1.getMessage());

    long maintenanceTimeInterval = forkUtils.getManager().getDynamicPropertiesStore()
        .getMaintenanceTimeInterval();

    long hardForkTime =
        ((ForkBlockVersionEnum.VERSION_4_8_2.getHardForkTime() - 1) / maintenanceTimeInterval + 1)
            * maintenanceTimeInterval;
    forkUtils.getManager().getDynamicPropertiesStore()
        .saveLatestBlockHeaderTimestamp(hardForkTime + 1);

    stats = new byte[27];
    Arrays.fill(stats, (byte) 1);
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_2.getValue(), stats);

    // Should fail because the proposal value is invalid
    ContractValidateException e2 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_HARDEN_RESOURCE_CALCULATION.getCode(), 2));
    Assert.assertEquals(
        "This value[ALLOW_HARDEN_RESOURCE_CALCULATION] is only allowed to be 1",
        e2.getMessage());

    dynamicPropertiesStore.saveAllowHardenResourceCalculation(1);
    ContractValidateException e3 = Assert.assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
            ProposalType.ALLOW_HARDEN_RESOURCE_CALCULATION.getCode(), 1));
    Assert.assertEquals(
        "[ALLOW_HARDEN_RESOURCE_CALCULATION] has been valid, no need to propose again",
        e3.getMessage());
  }

  private void testAllowTvmPragueProposal() {
    byte[] stats = new byte[27];
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_2.getValue(), stats);
    try {
      ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
          ProposalType.ALLOW_TVM_PRAGUE.getCode(), 1);
      Assert.fail();
    } catch (ContractValidateException e) {
      Assert.assertEquals(
          "Bad chain parameter id [ALLOW_TVM_PRAGUE]",
          e.getMessage());
    }

    long maintenanceTimeInterval = forkUtils.getManager().getDynamicPropertiesStore()
        .getMaintenanceTimeInterval();
    long hardForkTime =
        ((ForkBlockVersionEnum.VERSION_4_8_2.getHardForkTime() - 1) / maintenanceTimeInterval + 1)
            * maintenanceTimeInterval;
    forkUtils.getManager().getDynamicPropertiesStore()
        .saveLatestBlockHeaderTimestamp(hardForkTime + 1);

    stats = new byte[27];
    Arrays.fill(stats, (byte) 1);
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_2.getValue(), stats);

    // Fork passed but Shanghai not yet enacted: prague validator must refuse,
    // since the deployed bytecode uses PUSH0 (gated on ALLOW_TVM_SHANGHAI).
    try {
      ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
          ProposalType.ALLOW_TVM_PRAGUE.getCode(), 1);
      Assert.fail();
    } catch (ContractValidateException e) {
      Assert.assertEquals(
          "[ALLOW_TVM_PRAGUE] requires [ALLOW_TVM_SHANGHAI] to be enacted first",
          e.getMessage());
    }

    dynamicPropertiesStore.saveAllowTvmShangHai(1);

    try {
      ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
          ProposalType.ALLOW_TVM_PRAGUE.getCode(), 2);
      Assert.fail();
    } catch (ContractValidateException e) {
      Assert.assertEquals(
          "This value[ALLOW_TVM_PRAGUE] is only allowed to be 1",
          e.getMessage());
    }

    dynamicPropertiesStore.saveAllowTvmPrague(1);
    try {
      ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
          ProposalType.ALLOW_TVM_PRAGUE.getCode(), 1);
      Assert.fail();
    } catch (ContractValidateException e) {
      Assert.assertEquals(
          "[ALLOW_TVM_PRAGUE] has been valid, no need to propose again",
          e.getMessage());
    }
  }

  private void testAllowHardenExchangeCalculationProposal() {
    long code = ProposalType.ALLOW_HARDEN_EXCHANGE_CALCULATION.getCode();
    ThrowingRunnable proposeZero = () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
        code, 0);
    ThrowingRunnable proposeOne = () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
        code, 1);
    ThrowingRunnable proposeTwo = () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
        code, 2);

    byte[] stats = new byte[27];
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_1.getValue(), stats);
    long maintenanceTimeInterval = forkUtils.getManager().getDynamicPropertiesStore()
        .getMaintenanceTimeInterval();
    long hardForkTime =
        ((ForkBlockVersionEnum.VERSION_4_8_2.getHardForkTime() - 1) / maintenanceTimeInterval + 1)
            * maintenanceTimeInterval;
    forkUtils.getManager().getDynamicPropertiesStore()
        .saveLatestBlockHeaderTimestamp(hardForkTime - 1);

    // 1) before fork 4.8.2 -> rejected
    ContractValidateException thrown = assertThrows(ContractValidateException.class, proposeOne);
    assertEquals("Bad chain parameter id [ALLOW_HARDEN_EXCHANGE_CALCULATION]",
        thrown.getMessage());

    forkUtils.getManager().getDynamicPropertiesStore()
        .saveLatestBlockHeaderTimestamp(hardForkTime + 1);
    Arrays.fill(stats, (byte) 1);
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_2.getValue(), stats);

    // 2) value not in {0, 1} -> rejected
    thrown = assertThrows(ContractValidateException.class, proposeTwo);
    assertEquals("This value[ALLOW_HARDEN_EXCHANGE_CALCULATION] is only allowed to be 0 or 1",
        thrown.getMessage());

    // 3) current value is 0 (default), proposing 0 again -> rejected
    thrown = assertThrows(ContractValidateException.class, proposeZero);
    assertEquals("[ALLOW_HARDEN_EXCHANGE_CALCULATION] has been set to 0, no need to propose again",
        thrown.getMessage());

    // 4) value=1 to enable -> ok
    try {
      proposeOne.run();
    } catch (Throwable e) {
      Assert.fail("Should pass when toggling 0 -> 1: " + e.getMessage());
    }

    // 5) after activation, proposing 1 again -> rejected
    dynamicPropertiesStore.saveAllowHardenExchangeCalculation(1);
    thrown = assertThrows(ContractValidateException.class, proposeOne);
    assertEquals("[ALLOW_HARDEN_EXCHANGE_CALCULATION] has been set to 1, no need to propose again",
        thrown.getMessage());

    // 6) value=0 to disable -> ok (toggle back off)
    try {
      proposeZero.run();
    } catch (Throwable e) {
      Assert.fail("Should pass when toggling 1 -> 0: " + e.getMessage());
    }
  }

  private void testAllowStrictEcdsaValidationProposal() {
    long code = ProposalType.ALLOW_STRICT_ECDSA_VALIDATION.getCode();
    ThrowingRunnable proposeZero = () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
        code, 0);
    ThrowingRunnable proposeOne = () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
        code, 1);

    ContractValidateException thrown = assertThrows(ContractValidateException.class, proposeOne);
    assertEquals("Bad chain parameter id [ALLOW_STRICT_ECDSA_VALIDATION]",
        thrown.getMessage());

    activateFork(ForkBlockVersionEnum.VERSION_4_8_2_4_PQ1);
    thrown = assertThrows(ContractValidateException.class, proposeOne);
    assertEquals("Bad chain parameter id [ALLOW_STRICT_ECDSA_VALIDATION]",
        thrown.getMessage());

    activateFork(ForkBlockVersionEnum.VERSION_4_8_3_PQ1);

    thrown = assertThrows(ContractValidateException.class, proposeZero);
    assertEquals("This value[ALLOW_STRICT_ECDSA_VALIDATION] is only allowed to be 1",
        thrown.getMessage());

    try {
      proposeOne.run();
    } catch (Throwable e) {
      Assert.fail("Should allow one-way activation: " + e.getMessage());
    }

    dynamicPropertiesStore.saveAllowStrictEcdsaValidation(1);
    thrown = assertThrows(ContractValidateException.class, proposeOne);
    assertEquals(
        "[ALLOW_STRICT_ECDSA_VALIDATION] has been valid, no need to propose again",
        thrown.getMessage());
  }

  /**
   * CLOSE_EXCHANGE(101): fork gate, step-by-step progression, and the close-level lockout of
   * the legacy exchange parameters 12 (EXCHANGE_CREATE_FEE) and 98
   * (ALLOW_HARDEN_EXCHANGE_CALCULATION): freely proposable at level 0, rejected once the
   * level reaches 1.
   * Runs after testAllowStrictEcdsaValidationProposal, so VERSION_4_8_2_4_PQ1 has passed but
   * VERSION_4_8_3_PQ1 has not when this method starts.
   */
  private void testCloseExchangeProposal() {
    long code = ProposalType.CLOSE_EXCHANGE.getCode();
    long exchangeCreateFeeCode = ProposalType.EXCHANGE_CREATE_FEE.getCode();
    long hardenExchangeCode = ProposalType.ALLOW_HARDEN_EXCHANGE_CALCULATION.getCode();

    // 1) fork VERSION_4_8_3_PQ1 not passed yet -> rejected, even though 4.8.2.4 passed
    ContractValidateException thrown = assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, code, 1));
    assertEquals("Bad chain parameter id [CLOSE_EXCHANGE]", thrown.getMessage());

    // 2) at close level 0, legacy EXCHANGE_CREATE_FEE is still proposable
    try {
      ProposalUtil.validator(dynamicPropertiesStore, forkUtils, exchangeCreateFeeCode,
          1024_000_000L);
    } catch (ContractValidateException e) {
      Assert.fail("EXCHANGE_CREATE_FEE must stay proposable at close level 0: "
          + e.getMessage());
    }

    // 3) activate VERSION_4_8_3_PQ1 (hardForkTime is long past, so the next maintenance
    //    interval activates it; filling all stats slots satisfies the rate threshold)
    activateFork(ForkBlockVersionEnum.VERSION_4_8_3_PQ1);

    // 3b) passing the fork alone must NOT lock the legacy exchange parameters -
    // lockout is driven by the close level, which is still 0 here
    try {
      ProposalUtil.validator(dynamicPropertiesStore, forkUtils, exchangeCreateFeeCode,
          1024_000_000L);
    } catch (ContractValidateException e) {
      Assert.fail("EXCHANGE_CREATE_FEE must stay proposable while close level is 0: "
          + e.getMessage());
    }
    try {
      ProposalUtil.validator(dynamicPropertiesStore, forkUtils, hardenExchangeCode, 0);
    } catch (ContractValidateException e) {
      Assert.fail("ALLOW_HARDEN_EXCHANGE_CALCULATION must stay proposable while close "
          + "level is 0: " + e.getMessage());
    }

    // negative control: an unrelated parameter stays proposable regardless
    try {
      ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
          ProposalType.ENERGY_FEE.getCode(), 100L);
    } catch (ContractValidateException e) {
      Assert.fail("ENERGY_FEE must stay proposable: " + e.getMessage());
    }

    // 5) stepwise progression from current=0: jump to 2 is rejected
    thrown = assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, code, 2));
    assertEquals("This value[CLOSE_EXCHANGE] must be greater than the current value "
        + "and within [1,2]", thrown.getMessage());

    // 6) proposing the current value again is rejected
    thrown = assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, code, 0));
    assertEquals("[CLOSE_EXCHANGE] has been set to 0, no need to propose again",
        thrown.getMessage());

    // 7) negative and out-of-range values are rejected
    thrown = assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, code, -1));
    assertEquals("This value[CLOSE_EXCHANGE] must be greater than the current value "
        + "and within [1,2]", thrown.getMessage());

    thrown = assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, code, LONG_VALUE + 1));
    assertEquals("This value[CLOSE_EXCHANGE] must be greater than the current value "
        + "and within [1,2]", thrown.getMessage());

    // 8) current=0 -> only value 1 passes; applying it makes 1 the current value
    try {
      ProposalUtil.validator(dynamicPropertiesStore, forkUtils, code, 1);
    } catch (ContractValidateException e) {
      Assert.fail("0 -> 1 must be allowed: " + e.getMessage());
    }
    ProposalCapsule proposalCapsule = new ProposalCapsule(
        Protocol.Proposal.newBuilder().putParameters(code, 1).build());
    ProposalService.process(dbManager, proposalCapsule);

    thrown = assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, code, 1));
    assertEquals("[CLOSE_EXCHANGE] has been set to 1, no need to propose again",
        thrown.getMessage());

    // 8b) once the close level reaches 1, legacy exchange parameters are locked out
    thrown = assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, exchangeCreateFeeCode,
            1024_000_000L));
    assertEquals("Bad chain parameter id [EXCHANGE_CREATE_FEE]", thrown.getMessage());

    thrown = assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, hardenExchangeCode, 0));
    assertEquals("Bad chain parameter id", thrown.getMessage());

    // 9) current=1 -> only value 2 passes
    thrown = assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, code, 3));
    assertEquals("This value[CLOSE_EXCHANGE] must be greater than the current value "
        + "and within [1,2]", thrown.getMessage());

    try {
      ProposalUtil.validator(dynamicPropertiesStore, forkUtils, code, 2);
    } catch (ContractValidateException e) {
      Assert.fail("1 -> 2 must be allowed: " + e.getMessage());
    }
    proposalCapsule = new ProposalCapsule(
        Protocol.Proposal.newBuilder().putParameters(code, 2).build());
    ProposalService.process(dbManager, proposalCapsule);

    // 10) current=2 is final: both lower and upper values are rejected, no level 3 exists
    thrown = assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, code, 1));
    assertEquals(
        "This value[CLOSE_EXCHANGE] must be greater than the current value and within [1,2]",
        thrown.getMessage());

    thrown = assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, code, 2));
    assertEquals("[CLOSE_EXCHANGE] has been set to 2, no need to propose again",
        thrown.getMessage());
  }

  private void testAllowOptimizeTvmStorageKeyProposal() {
    long legacy = ProposalType.ALLOW_OPTIMIZE_TVM_STORAGE.getCode();
    long code = ProposalType.ALLOW_OPTIMIZE_TVM_STORAGE_KEY.getCode();
    byte[] cleared = new byte[27];
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_2_3_PQ1.getValue(), cleared);
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_2_4_PQ1.getValue(), cleared);
    dynamicPropertiesStore.saveAllowOptimizeTvmStorage(0);

    ContractValidateException bannedEx = assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, legacy, 1));
    assertEquals("Bad chain parameter id [ALLOW_OPTIMIZE_TVM_STORAGE]", bannedEx.getMessage());

    activateFork(ForkBlockVersionEnum.VERSION_4_8_2_3_PQ1);
    ContractValidateException newBeforeFork = assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, code, 1));
    assertEquals("Bad chain parameter id [ALLOW_OPTIMIZE_TVM_STORAGE_KEY]",
        newBeforeFork.getMessage());
    ContractValidateException legacyValue = assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, legacy, 0));
    assertEquals("This value[ALLOW_OPTIMIZE_TVM_STORAGE] is only allowed to be 1",
        legacyValue.getMessage());
    try {
      ProposalUtil.validator(dynamicPropertiesStore, forkUtils, legacy, 1);
    } catch (ContractValidateException e) {
      Assert.fail(e.getMessage());
    }
    Protocol.Proposal legacyProposal = Protocol.Proposal.newBuilder()
        .putParameters(legacy, 1).build();
    Assert.assertTrue(ProposalService.process(dbManager, new ProposalCapsule(legacyProposal)));
    Assert.assertEquals(1L, dynamicPropertiesStore.getAllowOptimizeTvmStorage());
    Assert.assertTrue(dynamicPropertiesStore.allowTvmStorageOptimization());
    Assert.assertFalse(dynamicPropertiesStore.allowOptimizeTvmStorageKey());
    ContractValidateException legacyAgain = assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, legacy, 1));
    assertEquals("[ALLOW_OPTIMIZE_TVM_STORAGE] has been valid, no need to propose again",
        legacyAgain.getMessage());

    dynamicPropertiesStore.saveAllowOptimizeTvmStorage(0);
    activateFork(ForkBlockVersionEnum.VERSION_4_8_2_4_PQ1);

    try {
      ProposalUtil.validator(dynamicPropertiesStore, forkUtils, legacy, 1);
    } catch (ContractValidateException e) {
      Assert.fail(e.getMessage());
    }
    Assert.assertTrue(ProposalService.process(dbManager, new ProposalCapsule(legacyProposal)));
    Assert.assertEquals(1L, dynamicPropertiesStore.getAllowOptimizeTvmStorage());

    ContractValidateException badValue = assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, code, 0));
    assertEquals("This value[ALLOW_OPTIMIZE_TVM_STORAGE_KEY] is only allowed to be 1",
        badValue.getMessage());

    try {
      ProposalUtil.validator(dynamicPropertiesStore, forkUtils, code, 1);
    } catch (ContractValidateException e) {
      Assert.fail(e.getMessage());
    }

    Protocol.Proposal proposal = Protocol.Proposal.newBuilder().putParameters(code, 1).build();
    ProposalService.process(dbManager, new ProposalCapsule(proposal));
    Assert.assertEquals(1L, dynamicPropertiesStore.getAllowOptimizeTvmStorageKey());
    Assert.assertTrue(dynamicPropertiesStore.allowTvmStorageOptimization());

    ContractValidateException again = assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils, code, 1));
    assertEquals(
        "[ALLOW_OPTIMIZE_TVM_STORAGE_KEY] has been valid, no need to propose again",
        again.getMessage());
  }

  private void testAllowMarketTransaction() {
    ThrowingRunnable off = () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
        ProposalType.ALLOW_MARKET_TRANSACTION.getCode(), 0);
    ThrowingRunnable open = () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
        ProposalType.ALLOW_MARKET_TRANSACTION.getCode(), 1);
    String err = "Bad chain parameter id [ALLOW_MARKET_TRANSACTION]";

    ContractValidateException thrown = assertThrows(ContractValidateException.class, open);
    assertEquals(err, thrown.getMessage());

    activateFork(ForkBlockVersionEnum.VERSION_4_1);

    try {
      open.run();
    } catch (Throwable e) {
      Assert.fail(e.getMessage());
    }

    thrown = assertThrows(ContractValidateException.class, off);
    assertEquals("This value[ALLOW_MARKET_TRANSACTION] is only allowed to be 1",
        thrown.getMessage());

    activateFork(ForkBlockVersionEnum.VERSION_4_8_1);

    // TODO: ProposalUtil.ALLOW_MARKET_TRANSACTION does not reject proposals after VERSION_4_8_1
    // thrown = assertThrows(ContractValidateException.class, open);
    // assertEquals(err, thrown.getMessage());

    // thrown = assertThrows(ContractValidateException.class, off);
    // assertEquals(err, thrown.getMessage());
  }

  private void activateFork(ForkBlockVersionEnum forkVersion) {
    byte[] stats = new byte[27];
    Arrays.fill(stats, (byte) 1);
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(forkVersion.getValue(), stats);

    long maintenanceTimeInterval = forkUtils.getManager().getDynamicPropertiesStore()
        .getMaintenanceTimeInterval();
    long hardForkTime = ((forkVersion.getHardForkTime() - 1) / maintenanceTimeInterval + 1)
            * maintenanceTimeInterval;
    forkUtils.getManager().getDynamicPropertiesStore()
        .saveLatestBlockHeaderTimestamp(hardForkTime + 1);
  }

  @Test
  public void blockVersionCheck() {
    Assert.assertEquals(40, ForkBlockVersionEnum.VERSION_4_8_2_4_PQ1.getValue());
    Assert.assertEquals(41, ForkBlockVersionEnum.VERSION_4_8_3_PQ1.getValue());
    Assert.assertSame(ForkBlockVersionEnum.VERSION_4_8_3_PQ1,
        ForkBlockVersionEnum.getForkBlockVersionEnum(41));
    Assert.assertEquals(42, Parameter.ChainConstant.BLOCK_VERSION);
    Assert.assertSame(ForkBlockVersionEnum.VERSION_4_8_3_PQ2,
        ForkBlockVersionEnum.getForkBlockVersionEnum(Parameter.ChainConstant.BLOCK_VERSION));
    Assert.assertEquals(42, ForkBlockVersionEnum.VERSION_4_8_3_PQ2.getValue());
    Assert.assertEquals(80, ForkBlockVersionEnum.VERSION_4_8_3_PQ2.getHardForkRate());
    Assert.assertEquals(80, ForkBlockVersionEnum.VERSION_4_8_3_PQ1.getHardForkRate());
    Assert.assertEquals(1000L, ProposalType.ALLOW_FN_DSA_512.getCode());
    Assert.assertEquals(1001L, ProposalType.ALLOW_ML_DSA_44.getCode());
  }

  @Test
  public void validateAllowFnDsa512() {
    long code = ProposalType.ALLOW_FN_DSA_512.getCode();
    ThrowingRunnable proposeZero = () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
        code, 0);
    ThrowingRunnable proposeOne = () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
        code, 1);
    ThrowingRunnable proposeTwo = () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
        code, 2);

    forkUtils.init(dbManager.getChainBaseManager());
    byte[] stats = new byte[27];
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_1.getValue(), stats);
    long maintenanceTimeInterval = forkUtils.getManager().getDynamicPropertiesStore()
        .getMaintenanceTimeInterval();
    long hardForkTime =
        ((ForkBlockVersionEnum.VERSION_4_8_2_PQ1.getHardForkTime() - 1) / maintenanceTimeInterval
            + 1) * maintenanceTimeInterval;
    forkUtils.getManager().getDynamicPropertiesStore()
        .saveLatestBlockHeaderTimestamp(hardForkTime - 1);

    ContractValidateException thrown = assertThrows(ContractValidateException.class, proposeOne);
    assertEquals("Bad chain parameter id [ALLOW_FN_DSA_512]", thrown.getMessage());

    forkUtils.getManager().getDynamicPropertiesStore()
        .saveLatestBlockHeaderTimestamp(hardForkTime + 1);
    Arrays.fill(stats, (byte) 1);
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_2_PQ1.getValue(), stats);

    // 2) value not in {0, 1} -> rejected
    thrown = assertThrows(ContractValidateException.class, proposeTwo);
    assertEquals("This value[ALLOW_FN_DSA_512] is only allowed to be 0 or 1", thrown.getMessage());

    // 3) current value is 0 (default), proposing 0 again -> rejected
    thrown = assertThrows(ContractValidateException.class, proposeZero);
    assertEquals("[ALLOW_FN_DSA_512] has been set to 0, no need to propose again",
        thrown.getMessage());

    // 4) value=1 to enable -> ok
    try {
      proposeOne.run();
    } catch (Throwable e) {
      Assert.fail("Should pass when toggling 0 -> 1: " + e.getMessage());
    }

    // 5) after activation, proposing 1 again -> rejected
    dynamicPropertiesStore.saveAllowFnDsa512(1L);
    thrown = assertThrows(ContractValidateException.class, proposeOne);
    assertEquals("[ALLOW_FN_DSA_512] has been set to 1, no need to propose again",
        thrown.getMessage());

    // 6) value=0 to disable -> ok (toggle back off)
    try {
      proposeZero.run();
    } catch (Throwable e) {
      Assert.fail("Should pass when toggling 1 -> 0: " + e.getMessage());
    }
    dynamicPropertiesStore.saveAllowFnDsa512(0L);
  }

  @Test
  public void slhProposalsRequirePq2AndChangeStateIndependently() throws Exception {
    ForkController fork = Mockito.mock(ForkController.class);
    long nativeCode = ProposalType.ALLOW_SLH_DSA.getCode();
    long tvmCode = ProposalType.ALLOW_TVM_SLH_DSA.getCode();
    assertEquals(1002L, nativeCode);
    assertEquals(1003L, tvmCode);
    for (long code : new long[]{nativeCode, tvmCode}) {
      assertThrows(ContractValidateException.class,
          () -> ProposalUtil.validator(dynamicPropertiesStore, fork, code, 1));
    }
    Mockito.when(fork.pass(ForkBlockVersionEnum.VERSION_4_8_3_PQ2)).thenReturn(true);
    ConfigLoader.disable = false;
    try {
      assertSlhState(false, false);
      applySlhProposal(fork, nativeCode, 1);
      assertSlhState(true, false);
      applySlhProposal(fork, tvmCode, 1);
      assertSlhState(true, true);
      applySlhProposal(fork, nativeCode, 0);
      assertSlhState(false, true);
      applySlhProposal(fork, tvmCode, 0);
      assertSlhState(false, false);
    } finally {
      dynamicPropertiesStore.saveAllowSlhDsa(0);
      dynamicPropertiesStore.saveAllowTvmSlhDsa(0);
    }
  }

  private void applySlhProposal(ForkController fork, long code, long value)
      throws ContractValidateException {
    assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, fork, code, 2));
    ProposalUtil.validator(dynamicPropertiesStore, fork, code, value);
    ProposalCapsule proposal = new ProposalCapsule(Protocol.Proposal.newBuilder()
        .putParameters(code, value).build());
    Assert.assertTrue(ProposalService.process(dbManager, proposal));
    assertThrows(ContractValidateException.class,
        () -> ProposalUtil.validator(dynamicPropertiesStore, fork, code, value));
  }

  private void assertSlhState(boolean nativeEnabled, boolean tvmEnabled) {
    assertEquals(nativeEnabled, dynamicPropertiesStore.isPqSchemeAllowed(
        Protocol.PQScheme.SLH_DSA_SHA2_128S));
    assertEquals(nativeEnabled, dynamicPropertiesStore.isPqSchemeAllowed(
        Protocol.PQScheme.SLH_DSA_SHA2_128F));
    ConfigLoader.load(StoreFactory.getInstance(), false);
    for (int address : new int[]{0x0200001a, 0x0200001b, 0x0200001c}) {
      assertEquals(tvmEnabled, PrecompiledContracts.getContractForAddress(
          new DataWord(address)) != null);
    }
  }

  @Test
  public void validateAllowMlDsa44() {
    long code = ProposalType.ALLOW_ML_DSA_44.getCode();
    ThrowingRunnable proposeZero = () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
        code, 0);
    ThrowingRunnable proposeOne = () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
        code, 1);
    ThrowingRunnable proposeTwo = () -> ProposalUtil.validator(dynamicPropertiesStore, forkUtils,
        code, 2);

    forkUtils.init(dbManager.getChainBaseManager());
    byte[] stats = new byte[27];
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_1.getValue(), stats);
    long maintenanceTimeInterval = forkUtils.getManager().getDynamicPropertiesStore()
        .getMaintenanceTimeInterval();
    long hardForkTime =
        ((ForkBlockVersionEnum.VERSION_4_8_2_PQ1.getHardForkTime() - 1) / maintenanceTimeInterval
            + 1) * maintenanceTimeInterval;
    forkUtils.getManager().getDynamicPropertiesStore()
        .saveLatestBlockHeaderTimestamp(hardForkTime - 1);

    ContractValidateException thrown = assertThrows(ContractValidateException.class, proposeOne);
    assertEquals("Bad chain parameter id [ALLOW_ML_DSA_44]", thrown.getMessage());

    forkUtils.getManager().getDynamicPropertiesStore()
        .saveLatestBlockHeaderTimestamp(hardForkTime + 1);
    Arrays.fill(stats, (byte) 1);
    forkUtils.getManager().getDynamicPropertiesStore()
        .statsByVersion(ForkBlockVersionEnum.VERSION_4_8_2_PQ1.getValue(), stats);

    thrown = assertThrows(ContractValidateException.class, proposeTwo);
    assertEquals("This value[ALLOW_ML_DSA_44] is only allowed to be 0 or 1", thrown.getMessage());

    thrown = assertThrows(ContractValidateException.class, proposeZero);
    assertEquals("[ALLOW_ML_DSA_44] has been set to 0, no need to propose again",
        thrown.getMessage());

    try {
      proposeOne.run();
    } catch (Throwable e) {
      Assert.fail("Should pass when toggling 0 -> 1: " + e.getMessage());
    }

    dynamicPropertiesStore.saveAllowMlDsa44(1L);
    thrown = assertThrows(ContractValidateException.class, proposeOne);
    assertEquals("[ALLOW_ML_DSA_44] has been set to 1, no need to propose again",
        thrown.getMessage());

    try {
      proposeZero.run();
    } catch (Throwable e) {
      Assert.fail("Should pass when toggling 1 -> 0: " + e.getMessage());
    }
    dynamicPropertiesStore.saveAllowMlDsa44(0L);
  }
}
