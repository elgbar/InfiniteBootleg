package no.elg.infiniteBootleg.core.world

import com.badlogic.ashley.core.Entity
import com.badlogic.gdx.math.Vector2
import no.elg.infiniteBootleg.core.Settings
import no.elg.infiniteBootleg.core.items.Item
import no.elg.infiniteBootleg.core.items.ItemType
import no.elg.infiniteBootleg.core.items.StaffItem
import no.elg.infiniteBootleg.core.world.ecs.components.events.PhysicsEvent
import no.elg.infiniteBootleg.core.world.magic.Description
import no.elg.infiniteBootleg.core.world.magic.Equippable
import no.elg.infiniteBootleg.core.world.magic.Gem
import no.elg.infiniteBootleg.core.world.magic.MutableSpellState
import no.elg.infiniteBootleg.core.world.magic.Ring
import no.elg.infiniteBootleg.core.world.magic.SpellState
import no.elg.infiniteBootleg.core.world.magic.SpellState.Companion.gemPower
import no.elg.infiniteBootleg.core.world.magic.Wood
import no.elg.infiniteBootleg.core.world.magic.Wood.Companion.FIXED_DELAY_PERCENTAGE
import no.elg.infiniteBootleg.core.world.magic.Wood.Companion.VARIABLE_DELAY_PERCENTAGE
import no.elg.infiniteBootleg.protobuf.ElementKt.staff
import no.elg.infiniteBootleg.protobuf.ProtoWorld.Element as ProtoElement

value class Staff(val wood: Wood, val gems: List<Gem>, val rings: List<Ring>) :
  Equippable,
  ContainerElement,
  Description {

  init {
    check(gems.isNotEmpty()) { "A staff must have at least one gem" }
  }

  override val stateless: Boolean get() = false
  override val canBeHandled: Boolean get() = true
  override val isAlwaysPresent: Boolean get() = false

  override val displayName: String
    get() = wood.displayName

  private fun gemPowerExplained(gem: Gem): String {
    val type = gem.type
    val spellState = createSpellState(Entity(), Vector2.Zero)
    val actualPower = spellState.gemPower(gem)
    return "power=$actualPower ${type.powerDescription} of max=${type.maxPower} ${type.powerDescription}"
  }

  override val description: String
    get() = wood.type.description +
      gems.joinToString(separator = "\n", prefix = "\n") { gem -> "${gem.displayName} ${gem.type.description}\n\t\t${if (Settings.debug) gemPowerExplained(gem) else ""}" } +
      rings.joinToString(separator = "\n", prefix = if (rings.isNotEmpty()) "\n" else "") { "${it.displayName} ${it.type.description}" }

  fun createSpellState(entity: Entity, velocity: Vector2): MutableSpellState {
    val state = MutableSpellState(
      caster = entity,
      staff = this,
      spellRange = DEFAULT_SPELL_RANGE,
      fixedCastDelay = wood.type.castDelay * FIXED_DELAY_PERCENTAGE,
      variableCastDelay = wood.type.castDelay * VARIABLE_DELAY_PERCENTAGE,
      power = wood.rating.powerPercent,
      spellVelocity = velocity,
      entityModifications = mutableListOf()
    )
    wood.onSpellCreate(state)
    gems.forEach { it.onSpellCreate(state) }
    rings.forEach { it.onSpellCreate(state) }
    return state
  }

  fun onSpellCast(state: SpellState, spellEntity: Entity) {
    wood.onSpellCast(state, spellEntity)
    gems.forEach { it.onSpellCast(state, spellEntity) }
    rings.forEach { it.onSpellCast(state, spellEntity) }
  }

  fun onSpellLand(state: SpellState, spellEntity: Entity, event: PhysicsEvent.ContactBeginsEvent) {
    wood.onSpellLand(state, spellEntity)
    gems.forEach { it.onSpellLand(state, spellEntity) }
    rings.forEach { it.onSpellLand(state, spellEntity) }
  }

  override fun onEquip(entity: Entity) {
    wood.onEquip(entity)
    gems.forEach { it.onEquip(entity) }
    rings.forEach { it.onEquip(entity) }
  }

  override fun onUnequip(entity: Entity) {
    wood.onUnequip(entity)
    gems.forEach { it.onUnequip(entity) }
    rings.forEach { it.onUnequip(entity) }
  }

  override val itemType: ItemType get() = ItemType.TOOL
  override fun toItem(maxStock: UInt, stock: UInt): Item = StaffItem(this, maxStock, stock)

  companion object {

    const val DEFAULT_SPELL_SPEED = 10f
    const val DEFAULT_SPELL_RANGE = 32.0

    //    val textureRegion: RotatableTextureRegion get() = ClientMain.inst().assets.staffTexture
    fun ProtoElement.Staff.fromProto(): Staff =
      Staff(
        wood = Wood.fromProto(wood),
        gems = (listOf(primaryGem) + secondaryGemsList).mapNotNull(Gem.Companion::fromProto),
        rings = ringsList.mapNotNull(Ring.Companion::fromProto)
      )

    fun Staff.toProto(): ProtoElement.Staff =
      staff {
        wood = this@toProto.wood.toProto()
        val (firstGem, otherGems) = gems.firstOrNull()?.let { it to gems.drop(1) } ?: return@staff
        primaryGem = firstGem.toProto()
        secondaryGems += otherGems.map(Gem::toProto)
        rings += this@toProto.rings.map(Ring::toProto)
      }
  }
}
