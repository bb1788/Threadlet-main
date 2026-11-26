package freechips.rocketchip.tilelink

import chisel3._
import chisel3.simulator.EphemeralSimulator._
import org.scalatest.funsuite.AnyFunSuite

class TCTagCacheCoreElaborationSpec extends AnyFunSuite {
  test("elaborate the connected tag cache core") {
    simulate(new TCTagCacheCore(
      nSets = 4,
      nWays = 4,
      addressBits = 32,
      blockBytes = 64,
      beatBytes = 8,
      maxDataBytes = 256,
      idBits = 2
    )) { dut =>
      // Keep the request interface idle for one cycle.
      dut.io.xact.req.valid.poke(false.B)
      dut.io.xact.req.bits.id.poke(0.U)
      dut.io.xact.req.bits.addr.poke(0.U)
      dut.io.xact.req.bits.op.poke(TCTagOp.R)
      dut.io.xact.req.bits.data.poke(0.U)
      dut.io.xact.req.bits.mask.poke(0.U)
      dut.clock.step()
    }
  }
}
