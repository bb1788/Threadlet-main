package freechips.rocketchip.tilelink

import chisel3._
import chisel3.simulator.EphemeralSimulator._
import org.scalatest.funsuite.AnyFunSuite

class TCMemWriteTrackerSpec extends AnyFunSuite {
  test("write a nonzero tag into an empty mapping") {
    val layout = TagMemoryLayout(
      memBase = BigInt("80000000", 16),
      memBytes = BigInt("10000000", 16),
      tagBits = 4,
      mapRatio = 16
    )

    val address = layout.memBase
    val ttAddress = layout.tagBeatAddress(address, 8)
    val map0Address = layout.map0ByteAddress(address) & ~BigInt(7)
    val map1Address = layout.map1ByteAddress(address) & ~BigInt(7)

    simulate(new TCMemWriteTracker(32, 8, 2, 64, layout)) { dut =>
      dut.io.start.valid.poke(false.B)
      dut.io.start.bits.address.poke(0.U)
      dut.io.start.bits.tags.poke(0.U)
      dut.io.start.bits.mask.poke(0.U)

      dut.io.tc.req.ready.poke(true.B)
      dut.io.tc.resp.valid.poke(false.B)
      dut.io.tc.resp.bits.id.poke(1.U)
      dut.io.tc.resp.bits.hit.poke(true.B)
      dut.io.tc.resp.bits.data.poke(0.U)
      dut.io.tc.resp.bits.tcnt.poke(0.U)
      dut.clock.step()

      dut.io.start.ready.expect(true.B)
      dut.io.start.bits.address.poke(address.U)
      dut.io.start.bits.tags.poke("ha".U)
      dut.io.start.bits.mask.poke("hf".U)
      dut.io.start.valid.poke(true.B)
      dut.clock.step()
      dut.io.start.valid.poke(false.B)

      def respond(expectedOp: UInt, expectedAddress: BigInt): Unit = {
        dut.io.tc.req.valid.expect(true.B)
        dut.io.tc.req.bits.id.expect(1.U)
        dut.io.tc.req.bits.op.expect(expectedOp)
        dut.io.tc.req.bits.addr.expect(expectedAddress.U)
        dut.clock.step()

        dut.io.tc.resp.valid.poke(true.B)
        dut.clock.step()
        dut.io.tc.resp.valid.poke(false.B)
      }

      respond(TCTagOp.FL, map1Address)
      respond(TCTagOp.CL, map0Address)
      respond(TCTagOp.C, ttAddress)

      dut.io.tc.req.bits.data.expect("ha".U)
      dut.io.tc.req.bits.mask.expect("hf".U)
      respond(TCTagOp.W, ttAddress)

      dut.io.tc.req.bits.data.expect(1.U)
      dut.io.tc.req.bits.mask.expect(1.U)
      respond(TCTagOp.W, map0Address)

      dut.io.tc.req.bits.data.expect(1.U)
      dut.io.tc.req.bits.mask.expect(1.U)
      respond(TCTagOp.W, map1Address)

      dut.io.done.expect(true.B)
    }
  }
}
