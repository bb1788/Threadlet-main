package freechips.rocketchip.tilelink

import chisel3._
import chisel3.simulator.EphemeralSimulator._
import org.scalatest.funsuite.AnyFunSuite

class TagMemoryReadBufferSpec extends AnyFunSuite {
  test("select tags across three tag beats") {
    simulate(new TagMemoryReadBuffer(256, 8, 4)) { dut =>
      dut.io.clear.poke(true.B)
      dut.io.tagIn.valid.poke(false.B)
      dut.io.tagIn.bits.poke(0.U)
      dut.io.startBit.poke(32.U)
      dut.io.dataBeatIndex.poke(0.U)
      dut.clock.step()
      dut.io.clear.poke(false.B)

      def push(value: BigInt): Unit = {
        dut.io.tagIn.bits.poke(value.U)
        dut.io.tagIn.valid.poke(true.B)
        dut.io.tagIn.ready.expect(true.B)
        dut.clock.step()
        dut.io.tagIn.valid.poke(false.B)
      }

      def check(index: Int, value: Int): Unit = {
        dut.io.dataBeatIndex.poke(index.U)
        dut.io.tagValid.expect(true.B)
        dut.io.tagOut.expect(value.U)
      }

      // The first tag beat covers data beats 0 through 7.
      push(BigInt("1111111111111111", 16))
      check(0, 1)
      check(7, 1)
      dut.io.dataBeatIndex.poke(8.U)
      dut.io.tagValid.expect(false.B)

      // The second tag beat covers data beats 8 through 23.
      push(BigInt("2222222222222222", 16))
      check(8, 2)
      check(23, 2)
      dut.io.dataBeatIndex.poke(24.U)
      dut.io.tagValid.expect(false.B)

      // The third tag beat covers data beats 24 through 31.
      push(BigInt("3333333333333333", 16))
      check(24, 3)
      check(31, 3)

      // Starting another request invalidates the stored beats.
      dut.io.clear.poke(true.B)
      dut.clock.step()
      dut.io.clear.poke(false.B)
      dut.io.tagValid.expect(false.B)
    }
  }
}
