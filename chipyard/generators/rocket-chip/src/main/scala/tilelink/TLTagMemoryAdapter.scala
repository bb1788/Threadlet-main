package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

import org.chipsalliance.cde.config.Parameters
import org.chipsalliance.diplomacy._
import org.chipsalliance.diplomacy.lazymodule._

import freechips.rocketchip.subsystem.ExtMem

class TLTagMemoryAdapter(nSets: Int, nWays: Int, blockBytes: Int)(implicit p: Parameters) extends LazyModule {
  private val layout = p(TagMemoryLayoutKey).getOrElse {
    throw new IllegalArgumentException("Tag memory layout is missing")
  }
  private val memory = p(ExtMem).getOrElse {
    throw new IllegalArgumentException("External memory is missing")
  }
  private val beatBytes = memory.master.beatBytes
  private val maxDataBytes = memory.master.maxXferBytes

  val node = new TLTagMemoryNode(beatBytes, layout.tagBits)

  lazy val module = new Impl

  class Impl extends LazyModuleImp(this) {
    (node.in zip node.out).foreach { case ((in, edgeIn), (out, edgeOut)) =>
      require(!edgeIn.bundle.hasBCE && !edgeOut.bundle.hasBCE)

      val read = Module(new TCMemReadBurst(
        nSets = nSets,
        nWays = nWays,
        addressBits = edgeOut.bundle.addressBits,
        blockBytes = blockBytes,
        beatBytes = beatBytes,
        maxDataBytes = maxDataBytes,
        idBits = 2,
        bundle = edgeOut.bundle,
        layout = layout
      ))

    val write = Module(new TCMemWriteTracker(
        addressBits = edgeOut.bundle.addressBits,
        beatBytes = beatBytes,
        idBits = 2,
        maxDataBytes = maxDataBytes,
        layout = layout
      ))
    val putBuffer = Module(new TCMemPutBuffer(
      inBundle = edgeIn.bundle,
      outBundle = edgeOut.bundle,
      beatBytes = beatBytes,
      maxDataBytes = maxDataBytes,
      tagBits = layout.tagBits
    ))



    read.io.write.req.valid := write.io.tc.req.valid
    read.io.write.req.bits := write.io.tc.req.bits
    write.io.tc.req.ready := read.io.write.req.ready
    write.io.tc.resp := read.io.write.resp

      val sIdle :: sTags :: sSendData :: sDataResponse :: sPutCollect :: sPutReady :: sPutTagWait :: sPutReplay :: sPutResponse :: Nil = Enum(9)
      val state = RegInit(sIdle)
      val putBeatIndex =
        RegInit(0.U(math.max(1, log2Ceil(maxDataBytes / beatBytes)).W))

      val currentByteMask = putBuffer.io.byteMasks(putBeatIndex)

      val currentTagMask = VecInit(
        (0 until beatBytes / 8).map { i =>
          Fill(
            layout.tagBits,
            currentByteMask(i * 8 + 7, i * 8).orR
          )
        }
      ).asUInt

      write.io.start.valid := state === sPutReady
      write.io.start.bits.address :=
        (putBuffer.io.baseAddress & ~(beatBytes - 1).U(edgeOut.bundle.addressBits.W)) +
          (putBeatIndex << log2Ceil(beatBytes))
      write.io.start.bits.tags := putBuffer.io.tags(putBeatIndex)
      write.io.start.bits.mask := currentTagMask

      when(state === sPutCollect && putBuffer.io.readyForTags) {
        putBeatIndex := 0.U
        state := sPutReady
      }

      when(write.io.start.fire) {
        state := sPutTagWait
      }

      when(state === sPutTagWait && write.io.done) {
        when(putBeatIndex === putBuffer.io.beatCount - 1.U) {
          state := sPutReplay
        }.otherwise {
          putBeatIndex := putBeatIndex + 1.U
          state := sPutReady
        }
      }
      val isPut =
      in.a.bits.opcode === TLMessages.PutFullData ||
        in.a.bits.opcode === TLMessages.PutPartialData

      putBuffer.io.in.valid :=
        (state === sIdle || state === sPutCollect) &&
          in.a.valid && isPut
      putBuffer.io.in.bits := in.a.bits
      putBuffer.io.beginReplay :=
        state === sPutReplay && putBuffer.io.readyForTags
      putBuffer.io.replay.ready :=
        state === sPutReplay && out.a.ready

      when(state === sPutReplay && putBuffer.io.replayDone) {
        state := sPutResponse
      }

      when(state === sPutResponse && in.d.fire) {
        state := sIdle
      }
      val savedA = Reg(chiselTypeOf(in.a.bits))
      val dataBeatIndex =
        RegInit(0.U(log2Ceil(maxDataBytes / beatBytes).W))
      read.io.dataBeatIndex := dataBeatIndex

      // Accept one upstream Get and retain its address, size, and source.
      read.io.start.valid :=
        (state === sIdle) && in.a.valid &&
          (in.a.bits.opcode === TLMessages.Get)
      read.io.start.bits.address := in.a.bits.address
      read.io.start.bits.lgSize := in.a.bits.size

      in.a.ready :=
        Mux(
          isPut,
          (state === sIdle || state === sPutCollect) &&
            putBuffer.io.in.ready,
          (state === sIdle) &&
            in.a.bits.opcode === TLMessages.Get &&
            read.io.start.ready
        )

      when(in.a.fire && in.a.bits.opcode === TLMessages.Get) {
        assert(in.a.bits.size <= log2Ceil(maxDataBytes).U)
        savedA := in.a.bits
        dataBeatIndex := 0.U
        state := sTags
      }

      when(in.a.fire && isPut && state === sIdle) {
        state := sPutCollect
      }



      // Route tag memory traffic and replay the buffered Put.
      val tagTraffic =
        state === sTags ||
          state === sPutReady ||
          state === sPutTagWait

      out.a.valid :=
        (tagTraffic && read.io.a.valid) ||
          state === sSendData ||
          (state === sPutReplay && putBuffer.io.replay.valid)

      out.a.bits :=
        edgeOut.Get(
          savedA.source,
          savedA.address,
          savedA.size
        )._2

      when(tagTraffic) {
        out.a.bits := read.io.a.bits
      }

      when(state === sSendData) {
        out.a.bits.user.keydata.foreach { case (key, field) => savedA.user.lift(key).foreach(field := _) }
        out.a.bits.echo :<= savedA.echo
      }

      when(state === sPutReplay) {
        out.a.bits := putBuffer.io.replay.bits
      }

      read.io.a.ready := tagTraffic && out.a.ready

      when(state === sSendData && out.a.fire) {
        state := sDataResponse
      }

      // Give metadata responses to the read engine, not to the LLC.
      read.io.d.valid := tagTraffic && out.d.valid
      read.io.d.bits := out.d.bits

      out.d.ready :=
        Mux(
          tagTraffic,
          read.io.d.ready,
          Mux(
            state === sDataResponse,
            in.d.ready && read.io.tagValid,
            state === sPutResponse && in.d.ready
          )
        )

      when((state === sTags) && out.d.fire) {
        assert(!out.d.bits.denied && !out.d.bits.corrupt)
      }

      when((state === sTags) && read.io.done) {
        state := sSendData
      }

      // Return each data beat together with its matching tag.
      in.d.valid :=
        ((state === sDataResponse) &&
          out.d.valid && read.io.tagValid) ||
          ((state === sPutResponse) && out.d.valid)

      in.d.bits.opcode := out.d.bits.opcode
      in.d.bits.param := out.d.bits.param
      in.d.bits.size := out.d.bits.size
      in.d.bits.source := out.d.bits.source
      in.d.bits.sink := out.d.bits.sink
      in.d.bits.denied := out.d.bits.denied
      in.d.bits.data := out.d.bits.data
      in.d.bits.corrupt := out.d.bits.corrupt
      in.d.bits.echo :<= out.d.bits.echo
      in.d.bits.user := 0.U.asTypeOf(in.d.bits.user)
      in.d.bits.user.keydata.foreach { case (key, field) => out.d.bits.user.lift(key).foreach(field := _) }
      in.d.bits.user(TLDataTag) :=
        Mux(state === sDataResponse, read.io.tagOut, 0.U)

      val lastD = edgeOut.last(out.d)

      when((state === sDataResponse) && in.d.fire) {
        when(lastD) {
          state := sIdle
        }.otherwise {
          dataBeatIndex := dataBeatIndex + 1.U
        }
      }
    }
  }
}
