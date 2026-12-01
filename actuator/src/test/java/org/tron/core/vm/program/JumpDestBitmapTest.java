package org.tron.core.vm.program;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.util.HashSet;
import java.util.Random;
import java.util.Set;
import org.junit.After;
import org.junit.Test;
import org.tron.core.vm.Op;
import org.tron.core.vm.config.VMConfig;

public class JumpDestBitmapTest {

  @After
  public void tearDown() {
    VMConfig.clearLocalSnapshot();
  }

  @Test
  public void bitmapMatchesTheOldJumpDestSet() {
    setResourceOptimization(true);
    assertSame(new byte[0], true);
    assertSame(new byte[] {op(Op.JUMPDEST)}, true);
    assertSame(new byte[] {op(Op.PUSH1), op(Op.JUMPDEST), op(Op.JUMPDEST)}, true);
    assertSame(new byte[] {op(Op.PUSH1), op(Op.JUMPDEST)}, true);
    assertSame(truncatedPush32(), true);
    assertSame(everyPushWidth(), true);
    assertSame(allJumpDests(300), true);

    ProgramPrecompile analysis = ProgramPrecompile.compile(new byte[] {op(Op.JUMPDEST)});
    assertTrue(analysis.usesBitmap());
    assertEquals(false, analysis.hasJumpDest(-1));
    assertEquals(false, analysis.hasJumpDest(1));
    assertEquals(false, analysis.hasJumpDest(Integer.MIN_VALUE));
  }

  @Test
  public void singleJumpDestDoesNotSetOtherBits() {
    setResourceOptimization(true);
    for (int length = 1; length <= 65; length++) {
      for (int dest = 0; dest < length; dest++) {
        byte[] ops = new byte[length];
        ops[dest] = op(Op.JUMPDEST);
        ProgramPrecompile analysis = ProgramPrecompile.compile(ops);
        assertTrue(analysis.usesBitmap());
        for (int pc = -1; pc <= length; pc++) {
          assertEquals("length " + length + " dest " + dest + " pc " + pc,
              pc == dest, analysis.hasJumpDest(pc));
        }
      }
    }
  }

  @Test
  public void randomBytecodeMatchesTheOldJumpDestSet() {
    setResourceOptimization(true);
    Random random = new Random(0x5b60617fL);
    for (int sample = 0; sample < 10000; sample++) {
      byte[] ops = new byte[random.nextInt(8193)];
      random.nextBytes(ops);
      // Exercise both arbitrary bytecode and bytecode with densely packed destinations.
      if ((sample & 1) != 0) {
        for (int pc = 0; pc < ops.length; pc++) {
          if (random.nextInt(4) == 0) {
            ops[pc] = op(Op.JUMPDEST);
          }
        }
      }
      assertSame(ops, true);
    }
  }

  @Test
  public void proposalGateSelectsLegacyHashSetUntilResourceOptimizationActivates() {
    byte[][] samples = new byte[][] {
        new byte[0],
        new byte[] {op(Op.JUMPDEST)},
        new byte[] {op(Op.PUSH1), op(Op.JUMPDEST), op(Op.JUMPDEST)},
        new byte[] {op(Op.PUSH1), op(Op.JUMPDEST)},
        truncatedPush32(),
        everyPushWidth(),
        allJumpDests(300)
    };

    for (byte[] ops : samples) {
      setResourceOptimization(false);
      ProgramPrecompile legacy = assertSame(ops, false);

      setResourceOptimization(true);
      ProgramPrecompile bitmap = assertSame(ops, true);

      // Compiled instances must remain self-consistent across subsequent gate flips.
      setResourceOptimization(true);
      assertMatchesExpected(ops, legacy, oldJumpDests(ops));
      setResourceOptimization(false);
      assertMatchesExpected(ops, bitmap, oldJumpDests(ops));
    }
  }

  private static ProgramPrecompile assertSame(byte[] ops, boolean expectBitmap) {
    ProgramPrecompile analysis = ProgramPrecompile.compile(ops);
    if (expectBitmap) {
      assertTrue(analysis.usesBitmap());
    } else {
      assertFalse(analysis.usesBitmap());
    }
    assertMatchesExpected(ops, analysis, oldJumpDests(ops));
    return analysis;
  }

  private static void assertMatchesExpected(byte[] ops, ProgramPrecompile analysis,
      Set<Integer> expected) {
    for (int pc = -2; pc <= ops.length + 2; pc++) {
      assertEquals(ops.length + " pc " + pc, expected.contains(pc), analysis.hasJumpDest(pc));
    }
    assertEquals(false, analysis.hasJumpDest(Integer.MIN_VALUE));
    assertEquals(false, analysis.hasJumpDest(Integer.MAX_VALUE));
  }

  private static void setResourceOptimization(boolean enabled) {
    VMConfig.Snapshot snapshot = new VMConfig.Snapshot();
    snapshot.allowTvmResourceOptimization = enabled;
    VMConfig.setLocalSnapshot(snapshot);
  }

  private static Set<Integer> oldJumpDests(byte[] ops) {
    Set<Integer> jumpDest = new HashSet<>();
    for (int i = 0; i < ops.length; ++i) {
      int op = ops[i] & 0xff;
      if (op == Op.JUMPDEST) {
        jumpDest.add(i);
      }
      if (op >= Op.PUSH1 && op <= Op.PUSH32) {
        i += op - Op.PUSH1 + 1;
      }
    }
    return jumpDest;
  }

  private static byte[] truncatedPush32() {
    byte[] ops = new byte[10];
    ops[0] = op(Op.PUSH32);
    ops[3] = op(Op.JUMPDEST);
    return ops;
  }

  private static byte[] everyPushWidth() {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    for (int width = 1; width <= 32; width++) {
      for (int align = 0; align < 8; align++) {
        for (int pad = 0; pad < align; pad++) {
          out.write(0);
        }
        out.write(op(Op.PUSH1 + width - 1));
        for (int n = 0; n < width; n++) {
          out.write(n == width - 1 ? op(Op.JUMPDEST) : 0);
        }
        out.write(op(Op.JUMPDEST));
      }
    }
    return out.toByteArray();
  }

  private static byte op(int opcode) {
    return (byte) opcode;
  }

  private static byte[] allJumpDests(int length) {
    byte[] ops = new byte[length];
    for (int i = 0; i < ops.length; i++) {
      ops[i] = op(Op.JUMPDEST);
    }
    return ops;
  }
}
