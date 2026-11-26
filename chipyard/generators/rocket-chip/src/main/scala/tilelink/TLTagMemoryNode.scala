package freechips.rocketchip.tilelink

import org.chipsalliance.diplomacy.ValName

class TLTagMemoryNode(beatBytes: Int, tagBits: Int)(
  implicit valName: ValName
) extends TLAdapterNode(
  clientFn = { upstream =>
    upstream.v1copy(
      requestFields =
        upstream.requestFields.filterNot(_.key == TLDataTag),
      responseKeys =
        upstream.responseKeys.filterNot(_ == TLDataTag)
    )
  },
  managerFn = { downstream =>
    downstream.v1copy(
      requestKeys =
        downstream.requestKeys :+ TLDataTag,
      responseFields =
        downstream.responseFields :+ TLDataTagField(beatBytes, tagBits)
    )
  }
) {
  require(beatBytes > 0 && beatBytes % 8 == 0)
  require(tagBits > 0)
}
