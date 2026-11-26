package freechips.rocketchip.rocket

import org.chipsalliance.cde.config.Field

case object UseTagMem extends Field[Boolean](false)
case object TagBits extends Field[Int](4)
case object TagMapRatio extends Field[Int](16)
