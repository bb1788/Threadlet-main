package freechips.rocketchip.tilelink

import chisel3._
import chisel3.simulator.EphemeralSimulator._
import org.scalatest.funsuite.AnyFunSuite

class TCMetadataArraySpec extends AnyFunSuite {
  test("metadata lookup misses before write and hits after write") {
    simulate(new TCMetadataArray(
      nSets = 4,
      nWays = 4,
      tagAddressBits = 12,
      countBits = 4,
      idBits = 2
    )) { dut =>
      dut.io.read.valid.poke(false.B)
      dut.io.read.bits.set.poke(0.U)
      dut.io.read.bits.tag.poke(0.U)
      dut.io.read.bits.id.poke(0.U)

      dut.io.write.valid.poke(false.B)
      dut.io.write.bits.set.poke(0.U)
      dut.io.write.bits.way.poke(0.U)
      dut.io.write.bits.meta.tag.poke(0.U)
      dut.io.write.bits.meta.tcnt.poke(0.U)
      dut.io.write.bits.meta.state.poke(TCMetadata.Invalid)

      // The set is empty before the first write.
      dut.io.read.bits.set.poke(1.U)
      dut.io.read.bits.tag.poke(0x123.U)
      dut.io.read.bits.id.poke(1.U)
      dut.io.read.valid.poke(true.B)
      dut.io.read.ready.expect(true.B)
      dut.clock.step()
      dut.io.read.valid.poke(false.B)
      dut.clock.step()
      dut.io.resp.valid.expect(true.B)
      dut.io.resp.bits.id.expect(1.U)
      dut.io.resp.bits.hit.expect(false.B)

      // Store address 0x123 in way 2 of set 1.
      dut.io.write.bits.set.poke(1.U)
      dut.io.write.bits.way.poke(2.U)
      dut.io.write.bits.meta.tag.poke(0x123.U)
      dut.io.write.bits.meta.tcnt.poke(3.U)
      dut.io.write.bits.meta.state.poke(TCMetadata.Clean)
      dut.io.write.valid.poke(true.B)
      dut.io.write.ready.expect(true.B)
      dut.clock.step()
      dut.io.write.valid.poke(false.B)

      // The same lookup must now find way 2.
      dut.io.read.valid.poke(true.B)
      dut.io.read.ready.expect(true.B)
      dut.clock.step()
      dut.io.read.valid.poke(false.B)
      dut.clock.step()
      dut.io.resp.valid.expect(true.B)
      dut.io.resp.bits.id.expect(1.U)
      dut.io.resp.bits.hit.expect(true.B)
      dut.io.resp.bits.way.expect(2.U)
      dut.io.resp.bits.meta.tcnt.expect(3.U)
    }
  }
}
