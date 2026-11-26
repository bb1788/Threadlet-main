package freechips.rocketchip.tilelink

import chisel3._
import chisel3.simulator.EphemeralSimulator._
import org.scalatest.funsuite.AnyFunSuite

class TCMemReadLookupSpec extends AnyFunSuite {
  test("read a tag through the tag table and mapping levels") {
    val layout = TagMemoryLayout(
      memBase = BigInt("80000000", 16),
      memBytes = BigInt("10000000", 16),
      tagBits = 4,
      mapRatio = 16
    )

    val dataAddress = layout.memBase
    val ttAddress = layout.tagBeatAddress(dataAddress, 8)
    val map0Address = layout.map0ByteAddress(dataAddress) & ~BigInt(7)
    val map1Address = layout.map1ByteAddress(dataAddress) & ~BigInt(7)

    simulate(new TCMemReadLookup(32, 8, 2, 64, layout)) { dut =>
      dut.io.start.valid.poke(false.B)
      dut.io.start.bits.poke(0.U)
      dut.io.tc.req.ready.poke(true.B)
      dut.io.tc.resp.valid.poke(false.B)
      dut.io.tc.resp.bits.id.poke(0.U)
      dut.io.tc.resp.bits.hit.poke(false.B)
      dut.io.tc.resp.bits.data.poke(0.U)
      dut.io.tc.resp.bits.tcnt.poke(0.U)
      dut.clock.step()

      def begin(): Unit = {
        dut.io.start.ready.expect(true.B)
        dut.io.start.bits.poke(dataAddress.U)
        dut.io.start.valid.poke(true.B)
        dut.clock.step()
        dut.io.start.valid.poke(false.B)
      }

      def reply(address: BigInt, op: UInt, hit: Boolean, data: BigInt): Unit = {
        dut.io.tc.req.valid.expect(true.B)
        dut.io.tc.req.bits.addr.expect(address.U)
        dut.io.tc.req.bits.op.expect(op)
        dut.clock.step()

        dut.io.tc.resp.bits.id.poke(0.U)
        dut.io.tc.resp.bits.hit.poke(hit.B)
        dut.io.tc.resp.bits.data.poke(data.U)
        dut.io.tc.resp.bits.tcnt.poke(0.U)
        dut.io.tc.resp.valid.poke(true.B)
        dut.clock.step()
        dut.io.tc.resp.valid.poke(false.B)
      }

      def checkResult(expected: BigInt): Unit = {
        dut.io.result.valid.expect(true.B)
        dut.io.result.bits.expect(expected.U)
        dut.clock.step()
      }

      // The tag table contains the requested tag.
      begin()
      reply(ttAddress, TCTagOp.R, hit = true, BigInt("a", 16))
      checkResult(BigInt("a", 16))

      // The tag table misses; map0 says the tag is zero.
      begin()
      reply(ttAddress, TCTagOp.R, hit = false, BigInt(0))
      reply(map0Address, TCTagOp.R, hit = true, BigInt(0))
      checkResult(BigInt(0))

      // Both the tag table and map0 miss; map1 leads back to map0 and the tag table.
      begin()
      reply(ttAddress, TCTagOp.R, hit = false, BigInt(0))
      reply(map0Address, TCTagOp.R, hit = false, BigInt(0))
      reply(map1Address, TCTagOp.F, hit = true, BigInt(1))
      reply(map0Address, TCTagOp.F, hit = true, BigInt(1))
      reply(ttAddress, TCTagOp.F, hit = true, BigInt("b", 16))
      checkResult(BigInt("b", 16))
    }
  }
}
