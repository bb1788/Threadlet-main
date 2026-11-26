package freechips.rocketchip.tilelink
import chisel3._
import org.chipsalliance.cde.config.Field
import chisel3.util.log2Ceil

  case class TagMemoryLayout( memBase: BigInt, memBytes: BigInt, tagBits: Int, mapRatio: Int) {
  require(memBase >= 0 && memBytes > 0)
  require(tagBits > 0 && 8 % tagBits == 0)
  require(mapRatio > 0 && (mapRatio & (mapRatio - 1)) == 0)

  val tagRatio = 64 / tagBits
  require(mapRatio >= tagRatio)
  require(memBytes % tagRatio == 0)

  val memEnd = memBase + memBytes

  // 从整段内存尾部留出标签表。
  val tagTableBytes = memBytes / tagRatio
  val tagBase = memEnd - tagTableBytes
  val dataBytes = tagBase - memBase

  // 映射区占用标签表末尾尚未用于数据标签的空间。
  require(tagTableBytes % mapRatio == 0)
  val map0Bytes = tagTableBytes / mapRatio
  val map0Base = memEnd - map0Bytes

  require(map0Bytes % mapRatio == 0)
  val map1Bytes = map0Bytes / mapRatio
  val map1Base = memEnd - map1Bytes

  // 检查实际数据标签不会写进 map0 区。
  require(dataBytes % tagRatio == 0)
  val usedTagBytes = dataBytes / tagRatio
  require(tagBase + usedTagBytes <= map0Base)

  def tagByteAddress(dataAddress: BigInt): BigInt = {
  require(dataAddress >= memBase && dataAddress < tagBase)
  val wordIndex = (dataAddress - memBase) / 8
  tagBase + (wordIndex * tagBits) / 8
  }

  def tagBitOffset(dataAddress: BigInt): Int = {
  require(dataAddress >= memBase && dataAddress < tagBase)
  val wordIndex = (dataAddress - memBase) / 8
  ((wordIndex * tagBits) % 8).toInt
  }

  def tagBeatAddress(dataAddress: BigInt, beatBytes: Int): BigInt = {
  require(beatBytes > 0 && (beatBytes & (beatBytes - 1)) == 0)
  val byteAddress = tagByteAddress(dataAddress)
  byteAddress - (byteAddress % beatBytes)
  }

  def tagByteOffsetInBeat(dataAddress: BigInt, beatBytes: Int): Int = {
  require(beatBytes > 0 && (beatBytes & (beatBytes - 1)) == 0)
  (tagByteAddress(dataAddress) % beatBytes).toInt
  }

  def tagBitOffsetInBeat(dataAddress: UInt, beatBytes: Int): UInt = {
  (tagByteOffsetInBeat(dataAddress, beatBytes) << 3) +
    tagBitOffset(dataAddress)
  }

  def tagBeatAddress(dataAddress: UInt, beatBytes: Int): UInt = {
  require(beatBytes > 0 && (beatBytes & (beatBytes - 1)) == 0)
  val byteAddress = tagByteAddress(dataAddress)
  byteAddress - (byteAddress % beatBytes.U)
  }

def tagByteOffsetInBeat(dataAddress: UInt, beatBytes: Int): UInt = {
  require(beatBytes > 0 && (beatBytes & (beatBytes - 1)) == 0)
  tagByteAddress(dataAddress) % beatBytes.U
}

  def tagByteAddress(dataAddress: UInt): UInt = {
  val tagsPerByte = 8 / tagBits
  val shift = 3 + java.lang.Integer.numberOfTrailingZeros(tagsPerByte)
  tagBase.U + ((dataAddress - memBase.U) >> shift)
  }

  def tagBitOffset(dataAddress: UInt): UInt = {
  val wordIndex = (dataAddress - memBase.U) >> 3
  ((wordIndex % (8 / tagBits).U) * tagBits.U)
  }

    def map0ByteAddress(dataAddress: BigInt): BigInt = {
    require(dataAddress >= memBase && dataAddress < tagBase)
    map0Base + (dataAddress - memBase) / (tagRatio * mapRatio)
  }

  def map1ByteAddress(dataAddress: BigInt): BigInt = {
    require(dataAddress >= memBase && dataAddress < tagBase)
    map1Base + (dataAddress - memBase) / (tagRatio * mapRatio * mapRatio)
  }

  def map0ByteAddress(dataAddress: UInt): UInt = {
    map0Base.U +
      ((dataAddress - memBase.U) >>
        log2Ceil(tagRatio * mapRatio))
  }

  def map1ByteAddress(dataAddress: UInt): UInt = {
    map1Base.U +
      ((dataAddress - memBase.U) >>
        log2Ceil(tagRatio * mapRatio * mapRatio))
  }

  def map0BitOffsetInBeat(dataAddress: UInt, beatBytes: Int): UInt = {
    require(beatBytes > 0 && (beatBytes & (beatBytes - 1)) == 0)
    val byteOffset = map0ByteAddress(dataAddress) % beatBytes.U
    val bitInByte =
      ((dataAddress - memBase.U) >>
        log2Ceil(tagRatio * mapRatio / 8)) & 7.U
    (byteOffset << 3) + bitInByte
  }

  def map1BitOffsetInBeat(dataAddress: UInt, beatBytes: Int): UInt = {
    require(beatBytes > 0 && (beatBytes & (beatBytes - 1)) == 0)
    val byteOffset = map1ByteAddress(dataAddress) % beatBytes.U
    val bitInByte =
      ((dataAddress - memBase.U) >>
        log2Ceil(tagRatio * mapRatio * mapRatio / 8)) & 7.U
    (byteOffset << 3) + bitInByte
  }
  require(dataBytes > 0 && map1Bytes > 0)
  require(tagBase < map0Base && map0Base < map1Base && map1Base < memEnd)
}

  case object TagMemoryLayoutKey extends Field[Option[TagMemoryLayout]](None)
