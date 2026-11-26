package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TCWritebackSend(
  blockBytes: Int,
  beatBytes: Int,
  bundle: TLBundleParameters
) extends Module {
  require(blockBytes > beatBytes && blockBytes % beatBytes == 0)
  require(bundle.dataBits == beatBytes * 8)
  require(bundle.addressBits > 0)

  private val rowsPerBlock = blockBytes / beatBytes
  require((rowsPerBlock & (rowsPerBlock - 1)) == 0)
  private val rowBits = log2Ceil(rowsPerBlock)

  val io = IO(new Bundle {
    val collected = Input(Bool())
    val blockAddress = Input(UInt(bundle.addressBits.W))
    val beats = Input(Vec(
      rowsPerBlock, UInt((beatBytes * 8).W)
    ))
    val source = Input(UInt(bundle.sourceBits.W))

    val a = Decoupled(new TLBundleA(bundle))
    val d = Flipped(Decoupled(new TLBundleD(bundle)))
    val done = Output(Bool())
  })

  val sIdle :: sSend :: sWaitAck :: Nil = Enum(3)
  val state = RegInit(sIdle)
  val beatIndex = RegInit(0.U(rowBits.W))
  val savedSource = Reg(UInt(bundle.sourceBits.W))

  when(state === sIdle && io.collected) {
    beatIndex := 0.U
    savedSource := io.source
    state := sSend
  }

  io.a.valid := state === sSend
  io.a.bits := 0.U.asTypeOf(io.a.bits)
  io.a.bits.opcode := TLMessages.PutFullData
  io.a.bits.size := log2Ceil(blockBytes).U
  io.a.bits.source := savedSource
  io.a.bits.address := io.blockAddress
  io.a.bits.mask := Fill(beatBytes, 1.U(1.W))
  io.a.bits.data := io.beats(beatIndex)
  io.a.bits.corrupt := false.B

  when(state === sSend && io.a.fire) {
    when(beatIndex === (rowsPerBlock - 1).U) {
      state := sWaitAck
    }.otherwise {
      beatIndex := beatIndex + 1.U
    }
  }

  io.d.ready := state === sWaitAck
  io.done := state === sWaitAck && io.d.fire

  when(io.done) {
    assert(io.d.bits.opcode === TLMessages.AccessAck)
    assert(io.d.bits.source === savedSource)
    assert(!io.d.bits.denied)
    state := sIdle
  }
}
