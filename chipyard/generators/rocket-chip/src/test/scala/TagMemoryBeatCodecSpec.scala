package freechips.rocketchip.tilelink

import chisel3._
import chisel3.simulator.EphemeralSimulator._
import org.scalatest.funsuite.AnyFunSuite

class TagMemoryBeatCodecSpec extends AnyFunSuite {
  class CodecDUT extends Module {
    val io = IO(new Bundle {
      val oldBeat = Input(UInt(64.W))
      val newValue = Input(UInt(32.W))
      val bitOffset = Input(UInt(6.W))
      val extracted = Output(UInt(32.W))
      val replaced = Output(UInt(64.W))
    })

    io.extracted :=
      TagMemoryBeatCodec.extract(io.oldBeat, io.bitOffset, 32, 8)

    io.replaced :=
      TagMemoryBeatCodec.replace(
        io.oldBeat, io.newValue, io.bitOffset, 32, 8
      )
  }

  test("更新一个缓存行的标签时保留同一拍中的另一半") {
    simulate(new CodecDUT) { dut =>
      dut.io.oldBeat.poke("h1122334455667788".U)
      dut.io.newValue.poke("hAABBCCDD".U)

      // 选择低 32 位。
      dut.io.bitOffset.poke(0.U)
      dut.io.extracted.expect("h55667788".U)
      dut.io.replaced.expect("h11223344AABBCCDD".U)

      // 选择高 32 位。
      dut.io.bitOffset.poke(32.U)
      dut.io.extracted.expect("h11223344".U)
      dut.io.replaced.expect("hAABBCCDD55667788".U)
    }
  }
}
