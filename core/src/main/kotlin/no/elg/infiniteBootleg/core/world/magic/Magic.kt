package no.elg.infiniteBootleg.core.world.magic

import com.badlogic.ashley.core.Entity
import io.github.oshai.kotlinlogging.KotlinLogging
import no.elg.infiniteBootleg.core.world.magic.parts.GemRating
import no.elg.infiniteBootleg.core.world.magic.parts.GemType
import no.elg.infiniteBootleg.core.world.magic.parts.RingRating
import no.elg.infiniteBootleg.core.world.magic.parts.RingType
import no.elg.infiniteBootleg.core.world.magic.parts.WoodRating
import no.elg.infiniteBootleg.core.world.magic.parts.WoodType
import no.elg.infiniteBootleg.protobuf.ElementKt.StaffKt.gem
import no.elg.infiniteBootleg.protobuf.ElementKt.StaffKt.ring
import no.elg.infiniteBootleg.protobuf.ElementKt.StaffKt.wood
import no.elg.infiniteBootleg.protobuf.ProtoWorld.Element as ProtoElement

private val logger = KotlinLogging.logger {}

value class Wood(val type: WoodType, val rating: WoodRating) :
  MagicEffects,
  Equippable,
  Named,
  Description {

  override val displayName: String
    get() = "${rating.displayName} ${type.displayName}"

  override val description: String
    get() = type.description

  override fun onSpellCreate(state: MutableSpellState) = type.onSpellCreate(state, rating)
  override fun onSpellCast(state: SpellState, spellEntity: Entity) = type.onSpellCast(state, spellEntity, rating)
  override fun onSpellLand(state: SpellState, spellEntity: Entity) = type.onSpellLand(state, spellEntity, rating)

  fun toProto(): ProtoElement.Staff.Wood =
    wood {
      this.type = this@Wood.type.displayName
      this.rating = this@Wood.rating.name
    }

  companion object {
    fun fromProto(proto: ProtoElement.Staff.Wood): Wood = Wood(WoodType.valueOf(proto.type), WoodRating.valueOf(proto.rating))
    const val FIXED_DELAY_PERCENTAGE: Double = 0.4
    const val VARIABLE_DELAY_PERCENTAGE: Double = 1.0 - FIXED_DELAY_PERCENTAGE
  }
}

value class Gem(val type: GemType, val rating: GemRating) :
  MagicEffects,
  Equippable,
  Named,
  Description {

  override val displayName: String
    get() = "${rating.displayName} ${type.displayName}"

  override val description: String
    get() = type.description

  override fun onSpellCreate(state: MutableSpellState) = type.onSpellCreate(state, rating)
  override fun onSpellCast(state: SpellState, spellEntity: Entity) = type.onSpellCast(state, spellEntity, rating)
  override fun onSpellLand(state: SpellState, spellEntity: Entity) = type.onSpellLand(state, spellEntity, rating)

  fun toProto(): ProtoElement.Staff.Gem =
    gem {
      this.type = this@Gem.type.displayName
      this.rating = this@Gem.rating.name
    }

  companion object {
    fun fromProto(proto: ProtoElement.Staff.Gem): Gem? = GemType.valueOf(proto.type)?.let { gemType -> Gem(gemType, GemRating.valueOf(proto.rating)) }
  }
}

value class Ring(val type: RingType<RingRating?>, val rating: RingRating?) :
  MagicEffects,
  Named,
  Equippable {

  override val displayName: String
    get() = if (rating != null) {
      "${rating.displayName} ${type.displayName}"
    } else {
      type.displayName
    }

  override fun onSpellCreate(state: MutableSpellState) = type.onSpellCreate(state, rating)
  override fun onSpellCast(state: SpellState, spellEntity: Entity) = type.onSpellCast(state, spellEntity, rating)
  override fun onSpellLand(state: SpellState, spellEntity: Entity) = type.onSpellLand(state, spellEntity, rating)

  fun toProto(): ProtoElement.Staff.Ring =
    ring {
      this.type = this@Ring.type.serializedName
      this@Ring.rating?.let { this.rating = it.name }
    }

  companion object {
    fun fromProto(proto: ProtoElement.Staff.Ring): Ring? =
      try {
        Ring(
          RingType.valueOf(proto.type),
          if (proto.hasRating()) RingRating.valueOf(proto.rating) else null
        )
      } catch (ex: IllegalArgumentException) {
        logger.error(ex) { "Failed to deserialize Ring for $proto" }
        null
      }
  }
}
