package no.elg.infiniteBootleg.core.inventory.container

import no.elg.infiniteBootleg.core.items.Item

/**
 * A slot in a container
 *
 * @author kheba
 */
value class IndexedItem(val index: Int, val content: Item?)
