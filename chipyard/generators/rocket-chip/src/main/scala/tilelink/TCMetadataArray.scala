package freechips.rocketchip.tilelink

import chisel3._
import chisel3.util._

import freechips.rocketchip.util.RandomReplacement

class TCMetadataArray(
  nSets: Int,
  nWays: Int,
  tagAddressBits: Int,
  countBits: Int,
  idBits: Int
) extends Module {
  require(nSets > 1 && nWays > 1)
  require(tagAddressBits > 0 && countBits > 0 && idBits > 0)



  val io = IO(new TCMetaIO( nSets, nWays, tagAddressBits, countBits, idBits))

  private val array =
    SyncReadMem(nSets, Vec(nWays, new TCMetadata(tagAddressBits, countBits)))

  // Track initialized entries because SyncReadMem has no reset contents.
  private val initialized = RegInit(VecInit(
    Seq.fill(nSets)(VecInit(Seq.fill(nWays)(false.B)))
  ))

  io.write.ready := true.B
  io.read.ready := !io.write.valid

  when(io.write.fire) {
    val writeMask = (0 until nWays).map(w => io.write.bits.way === w.U)
    array.write(
      io.write.bits.set,
      VecInit(Seq.fill(nWays)(io.write.bits.meta)),
      writeMask
    )
    initialized(io.write.bits.set)(io.write.bits.way) := true.B
  }

  val readFire = io.read.fire
  val readData = array.read(io.read.bits.set, readFire)
  val s1Valid = RegNext(readFire, false.B)
  val s1Id = RegEnable(io.read.bits.id, readFire)
  val s1Tag = RegEnable(io.read.bits.tag, readFire)
  val s1Initialized =
    RegEnable(initialized(io.read.bits.set), readFire)

  val matches = VecInit((0 until nWays).map { w =>
    s1Initialized(w) &&
      readData(w).isValid &&
      readData(w).tag === s1Tag
  })
  val hit = matches.asUInt.orR

  val replacer = new RandomReplacement(nWays)
  when(s1Valid && !hit) {
    replacer.miss
  }

  val s2Valid = RegNext(s1Valid, false.B)
  val s2Id = RegEnable(s1Id, s1Valid)
  val s2Hit = RegEnable(hit, s1Valid)
  val s2Match = RegEnable(matches.asUInt, s1Valid)
  val s2Replacement = RegEnable(replacer.way, s1Valid)
  val s2Data = RegEnable(readData, s1Valid)
  val s2Initialized = RegEnable(s1Initialized, s1Valid)

  val selectedWay =
    Mux(s2Hit, OHToUInt(s2Match), s2Replacement)

  io.resp.valid := s2Valid
  io.resp.bits.id := s2Id
  io.resp.bits.hit := s2Hit
  io.resp.bits.way := selectedWay
  io.resp.bits.meta := Mux(s2Initialized(selectedWay),s2Data(selectedWay),0.U.asTypeOf(io.resp.bits.meta))
}
