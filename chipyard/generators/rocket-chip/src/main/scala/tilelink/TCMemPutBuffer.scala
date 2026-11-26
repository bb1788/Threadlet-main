package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TCMemPutBuffer(
  inBundle: TLBundleParameters,
  outBundle: TLBundleParameters,
  beatBytes: Int,
  maxDataBytes: Int,
  tagBits: Int
) extends Module {
  require(beatBytes >= 8 && isPow2(beatBytes))
  require(maxDataBytes >= beatBytes && isPow2(maxDataBytes))
  require(inBundle.dataBits == beatBytes * 8)
  require(outBundle.dataBits == beatBytes * 8)
  require(inBundle.requestFields.exists(_.key == TLDataTag))

  private val maxBeats = maxDataBytes / beatBytes
  private val tagWidth = (beatBytes / 8) * tagBits
  private val countWidth = log2Ceil(maxBeats + 1)
  private val beatIndexWidth = math.max(1, log2Ceil(maxBeats))
  private val beatShift = log2Ceil(beatBytes)
  private val maxLgSize = log2Ceil(maxDataBytes)

  val io = IO(new Bundle {
    val in = Flipped(Decoupled(new TLBundleA(inBundle)))
    val replay = Decoupled(new TLBundleA(outBundle))

    val readyForTags = Output(Bool())
    val beginReplay = Input(Bool())
    val replayDone = Output(Bool())

    val beatCount = Output(UInt(countWidth.W))
    val baseAddress = Output(UInt(inBundle.addressBits.W))
    val tags = Output(Vec(maxBeats, UInt(tagWidth.W)))
    val byteMasks = Output(Vec(maxBeats, UInt(beatBytes.W)))
  })

  val sIdle :: sCollect :: sReady :: sReplay :: sDone :: Nil = Enum(5)
  val state = RegInit(sIdle)

  val saved = Reg(Vec(maxBeats, new TLBundleA(inBundle)))
  val needed = Reg(UInt(countWidth.W))
  val captureIndex = RegInit(0.U(beatIndexWidth.W))
  val replayIndex = RegInit(0.U(beatIndexWidth.W))

  // A transfer smaller than one beat still occupies one A-channel beat.
  val beatsFromSize = MuxLookup(
    io.in.bits.size,
    1.U(countWidth.W)
  )(
    (beatShift + 1 to maxLgSize).map { lg =>
      lg.U -> (BigInt(1) << (lg - beatShift)).U(countWidth.W)
    }
  )

  io.in.ready := state === sIdle || state === sCollect

  when(io.in.fire) {
    assert(
      io.in.bits.opcode === TLMessages.PutFullData ||
        io.in.bits.opcode === TLMessages.PutPartialData,
      "Put buffer accepts only Put requests"
    )

    when(state === sIdle) {
      assert(io.in.bits.size <= maxLgSize.U)
      saved(0) := io.in.bits
      needed := beatsFromSize

      when(beatsFromSize === 1.U) {
        state := sReady
      }.otherwise {
        captureIndex := 1.U
        state := sCollect
      }
    }.otherwise {
      assert(io.in.bits.opcode === saved(0).opcode)
      assert(io.in.bits.size === saved(0).size)
      assert(io.in.bits.source === saved(0).source)
      assert(io.in.bits.address === saved(0).address)

      saved(captureIndex) := io.in.bits

      when(captureIndex === needed - 1.U) {
        state := sReady
      }.otherwise {
        captureIndex := captureIndex + 1.U
      }
    }
  }

  io.readyForTags := state === sReady
  io.beatCount := needed
  io.baseAddress := saved(0).address

  for (i <- 0 until maxBeats) {
    io.tags(i) := saved(i).user(TLDataTag)
    io.byteMasks(i) := saved(i).mask
  }

  when(state === sReady && io.beginReplay) {
    replayIndex := 0.U
    state := sReplay
  }

  val current = saved(replayIndex)

  io.replay.valid := state === sReplay
  io.replay.bits.opcode := current.opcode
  io.replay.bits.param := current.param
  io.replay.bits.size := current.size
  io.replay.bits.source := current.source
  io.replay.bits.address := current.address
  io.replay.bits.mask := current.mask
  io.replay.bits.data := current.data
  io.replay.bits.corrupt := current.corrupt
  io.replay.bits.user := 0.U.asTypeOf(io.replay.bits.user)
  io.replay.bits.user.keydata.foreach { case (key, field) => current.user.lift(key).foreach(field := _) }
  io.replay.bits.echo := 0.U.asTypeOf(io.replay.bits.echo)
  io.replay.bits.echo :<= current.echo

  when(io.replay.fire) {
    when(replayIndex === needed - 1.U) {
      state := sDone
    }.otherwise {
      replayIndex := replayIndex + 1.U
    }
  }

  io.replayDone := state === sDone

  when(state === sDone) {
    state := sIdle
  }
}
