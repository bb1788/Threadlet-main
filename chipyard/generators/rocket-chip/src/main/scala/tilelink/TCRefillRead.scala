package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TCRefillRead(
  blockBytes: Int,
  beatBytes: Int,
  bundle: TLBundleParameters
) extends Module {
  require(blockBytes > beatBytes && blockBytes % beatBytes == 0)
  require(bundle.dataBits == beatBytes * 8)

  private val rowsPerBlock = blockBytes / beatBytes
  require((rowsPerBlock & (rowsPerBlock - 1)) == 0)
  private val rowBits = log2Ceil(rowsPerBlock)

  val io = IO(new Bundle {
    val start = Flipped(Decoupled(UInt(bundle.addressBits.W)))
    val source = Input(UInt(bundle.sourceBits.W))

    val a = Decoupled(new TLBundleA(bundle))
    val d = Flipped(Decoupled(new TLBundleD(bundle)))

    val beats = Output(Vec(
      rowsPerBlock, UInt((beatBytes * 8).W)
    ))
    val done = Output(Bool())
  })

  val sIdle :: sRequest :: sReceive :: sDone :: Nil = Enum(4)
  val state = RegInit(sIdle)

  val savedAddress = Reg(UInt(bundle.addressBits.W))
  val savedSource = Reg(UInt(bundle.sourceBits.W))
  val beatIndex = RegInit(0.U(rowBits.W))
  val buffer = Reg(Vec(
    rowsPerBlock, UInt((beatBytes * 8).W)
  ))

  io.start.ready := state === sIdle

  when(io.start.fire) {
    assert(
      (io.start.bits & (blockBytes - 1).U) === 0.U,
      "Tag cache refill address must be block aligned"
    )
    savedAddress := io.start.bits
    savedSource := io.source
    beatIndex := 0.U
    state := sRequest
  }

  io.a.valid := state === sRequest
  io.a.bits := 0.U.asTypeOf(io.a.bits)
  io.a.bits.opcode := TLMessages.Get
  io.a.bits.size := log2Ceil(blockBytes).U
  io.a.bits.source := savedSource
  io.a.bits.address := savedAddress
  io.a.bits.mask := Fill(beatBytes, 1.U(1.W))

  when(io.a.fire) {
    state := sReceive
  }

  io.d.ready := state === sReceive

  when(io.d.fire) {
    assert(io.d.bits.opcode === TLMessages.AccessAckData)
    assert(io.d.bits.source === savedSource)
    assert(!io.d.bits.denied)
    assert(!io.d.bits.corrupt)

    buffer(beatIndex) := io.d.bits.data
    when(beatIndex === (rowsPerBlock - 1).U) {
      state := sDone
    }.otherwise {
      beatIndex := beatIndex + 1.U
    }
  }

  io.beats := buffer
  io.done := state === sDone

  when(state === sDone) {
    state := sIdle
  }
}
