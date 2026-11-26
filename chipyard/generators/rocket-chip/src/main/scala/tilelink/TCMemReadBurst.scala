package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TCMemReadBurst(
  nSets: Int,
  nWays: Int,
  addressBits: Int,
  blockBytes: Int,
  beatBytes: Int,
  maxDataBytes: Int,
  idBits: Int,
  bundle: TLBundleParameters,
  layout: TagMemoryLayout
) extends Module {
  require(beatBytes >= 8 && isPow2(beatBytes))
  require(maxDataBytes >= beatBytes && maxDataBytes % beatBytes == 0)

  private val maxBeats = maxDataBytes / beatBytes
  private val tagWidth = (beatBytes / 8) * layout.tagBits
  private val countWidth = log2Ceil(maxBeats + 1)
  private val beatIndexWidth = math.max(1, log2Ceil(maxBeats))
  private val lgSizeWidth =
    math.max(1, log2Ceil(log2Ceil(maxDataBytes) + 1))
  private val beatShift = log2Ceil(beatBytes)

  val io = IO(new Bundle {
    val start = Flipped(Decoupled(new Bundle {
      val address = UInt(addressBits.W)
      val lgSize = UInt(lgSizeWidth.W)
    }))
    val dataBeatIndex = Input(UInt(beatIndexWidth.W))
    val tagOut = Output(UInt(tagWidth.W))
    val tagValid = Output(Bool())
    val done = Output(Bool())

    val write = Flipped(new TCTagXactIO(idBits, addressBits, beatBytes, maxDataBytes))

    val a = Decoupled(new TLBundleA(bundle))
    val d = Flipped(Decoupled(new TLBundleD(bundle)))
  })

  val readOneBeat = Module(new TCMemReadSystem(
    nSets, nWays, addressBits, blockBytes,
    beatBytes, maxDataBytes, idBits, bundle, layout
  ))

  val sIdle :: sSend :: sWait :: sDone :: Nil = Enum(4)
  val state = RegInit(sIdle)

  val firstAddress = Reg(UInt(addressBits.W))
  val needed = Reg(UInt(countWidth.W))
  val current = RegInit(0.U(countWidth.W))
  val received = RegInit(0.U(countWidth.W))
  val tags = Reg(Vec(maxBeats, UInt(tagWidth.W)))

  io.start.ready := state === sIdle

  when(io.start.fire) {
    val requestBytes = 1.U << io.start.bits.lgSize
    val beatsNeeded =
      (requestBytes + (beatBytes - 1).U) >> beatShift

    assert(io.start.bits.lgSize <= log2Ceil(maxDataBytes).U)
    assert(
      (io.start.bits.address & (requestBytes - 1.U)) === 0.U,
      "Tag read address must align to the request size"
    )
    assert(io.start.bits.address >= layout.memBase.U)
    assert(io.start.bits.address + requestBytes <= layout.tagBase.U)
    assert(beatsNeeded > 0.U && beatsNeeded <= maxBeats.U)

    firstAddress :=
      io.start.bits.address & (~(beatBytes - 1).U(addressBits.W))
    needed := beatsNeeded
    current := 0.U
    received := 0.U
    state := sSend
  }

  // Ask the single-beat reader for the next data beat's tags.
  readOneBeat.io.start.valid := state === sSend
  readOneBeat.io.start.bits :=
    firstAddress + (current << beatShift)

  when(readOneBeat.io.start.fire) {
    state := sWait
  }

  // Capture the result before asking for another beat.
  when(state === sWait && readOneBeat.io.result.valid) {
    tags(current) := readOneBeat.io.result.bits
    received := received + 1.U

    when(current === needed - 1.U) {
      state := sDone
    }.otherwise {
      current := current + 1.U
      state := sSend
    }
  }

  io.tagOut := tags(io.dataBeatIndex)
  io.tagValid := io.dataBeatIndex < received
  io.done := state === sDone

  when(state === sDone) {
    state := sIdle
  }

  io.a.valid := readOneBeat.io.a.valid
  io.a.bits := readOneBeat.io.a.bits
  readOneBeat.io.a.ready := io.a.ready

  readOneBeat.io.d.valid := io.d.valid
  readOneBeat.io.d.bits := io.d.bits
  io.d.ready := readOneBeat.io.d.ready

  readOneBeat.io.write.req.valid := io.write.req.valid
  readOneBeat.io.write.req.bits := io.write.req.bits
  io.write.req.ready := readOneBeat.io.write.req.ready
  io.write.resp := readOneBeat.io.write.resp
}
