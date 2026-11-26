package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

class TCMemReadLookup(
  addressBits: Int,
  beatBytes: Int,
  idBits: Int,
  maxDataBytes: Int,
  layout: TagMemoryLayout
) extends Module {
  require(beatBytes >= 8 && beatBytes % 8 == 0)
  require(idBits > 0)

  private val tagWidth = (beatBytes / 8) * layout.tagBits
  private val beatMask = (~(beatBytes - 1).U(addressBits.W))

  val io = IO(new Bundle {
    val start = Flipped(Decoupled(UInt(addressBits.W)))
    val tc = new TCTagXactIO(
      idBits, addressBits, beatBytes, maxDataBytes
    )
    val result = Valid(UInt(tagWidth.W))
  })

  val sIdle :: sSend :: sWait :: sResult :: Nil = Enum(4)
  val state = RegInit(sIdle)

  val pTT :: pTM0 :: pTM1 :: pTM0Fetch :: pTTFetch :: Nil = Enum(5)
  val phase = RegInit(pTT)

  val dataAddress = Reg(UInt(addressBits.W))
  val resultTags = RegInit(0.U(tagWidth.W))

  val ttAddress =
    layout.tagBeatAddress(dataAddress, beatBytes)
  val tm0Address =
    layout.map0ByteAddress(dataAddress) & beatMask
  val tm1Address =
    layout.map1ByteAddress(dataAddress) & beatMask

  io.start.ready := state === sIdle

  when(io.start.fire) {
    assert(io.start.bits >= layout.memBase.U)
    assert(io.start.bits + beatBytes.U <= layout.tagBase.U)
    assert(
      (io.start.bits & (beatBytes - 1).U) === 0.U,
      "Tag lookup address must be beat aligned"
    )
    dataAddress := io.start.bits
    resultTags := 0.U
    phase := pTT
    state := sSend
  }

  io.tc.req.valid := state === sSend
  io.tc.req.bits.id := 0.U
  io.tc.req.bits.data := 0.U
  io.tc.req.bits.mask := 0.U
  io.tc.req.bits.addr := MuxLookup(phase, ttAddress)(
    Seq(
        pTT -> ttAddress,
        pTM0 -> tm0Address,
        pTM1 -> tm1Address,
        pTM0Fetch -> tm0Address,
        pTTFetch -> ttAddress
    )
  )
  io.tc.req.bits.op := Mux(
    phase === pTT || phase === pTM0,
    TCTagOp.R,
    TCTagOp.F
  )

  when(io.tc.req.fire) {
    state := sWait
  }

  val ttTags = TagMemoryBeatCodec.extract(
    io.tc.resp.bits.data,
    layout.tagBitOffsetInBeat(dataAddress, beatBytes),
    tagWidth,
    beatBytes
  )
  val tm0Bit = TagMemoryBeatCodec.extract(
    io.tc.resp.bits.data,
    layout.map0BitOffsetInBeat(dataAddress, beatBytes),
    1,
    beatBytes
  )
  val tm1Bit = TagMemoryBeatCodec.extract(
    io.tc.resp.bits.data,
    layout.map1BitOffsetInBeat(dataAddress, beatBytes),
    1,
    beatBytes
  )

  when(state === sWait && io.tc.resp.valid) {
    assert(io.tc.resp.bits.id === 0.U)

    switch(phase) {
      is(pTT) {
        when(io.tc.resp.bits.hit) {
          resultTags := ttTags
          state := sResult
        }.otherwise {
          phase := pTM0
          state := sSend
        }
      }

      is(pTM0) {
        when(io.tc.resp.bits.hit) {
          when(tm0Bit.asBool) {
            phase := pTTFetch
            state := sSend
          }.otherwise {
            resultTags := 0.U
            state := sResult
          }
        }.otherwise {
          phase := pTM1
          state := sSend
        }
      }

      is(pTM1) {
        assert(io.tc.resp.bits.hit)
        when(tm1Bit.asBool) {
          phase := pTM0Fetch
          state := sSend
        }.otherwise {
          resultTags := 0.U
          state := sResult
        }
      }

      is(pTM0Fetch) {
        assert(io.tc.resp.bits.hit)
        when(tm0Bit.asBool) {
          phase := pTTFetch
          state := sSend
        }.otherwise {
          resultTags := 0.U
          state := sResult
        }
      }

      is(pTTFetch) {
        assert(io.tc.resp.bits.hit)
        resultTags := ttTags
        state := sResult
      }
    }
  }

  io.result.valid := state === sResult
  io.result.bits := resultTags

  when(state === sResult) {
    state := sIdle
  }
}
