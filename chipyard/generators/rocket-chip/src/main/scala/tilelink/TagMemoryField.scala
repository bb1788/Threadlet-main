package freechips.rocketchip.tilelink

import chisel3._
import freechips.rocketchip.util.{BundleField, DataKey}

case object TLDataTag extends DataKey[UInt]("dtag")

case class TLDataTagField(beatBytes: Int, tagBits: Int)
    extends BundleField[UInt](
      TLDataTag,
      Output(UInt(((beatBytes / 8) * tagBits).W)),
      x => x := 0.U
    ) {
  require(beatBytes > 0 && beatBytes % 8 == 0)
  require(tagBits > 0)
}
