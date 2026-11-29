package com.example.btproject2.models

import com.google.firebase.firestore.IgnoreExtraProperties
import com.google.firebase.firestore.PropertyName

/**
 * Custom node position coordinate override for an individual member card.
 */
@IgnoreExtraProperties
data class CustomNodePosition(
    @get:PropertyName("x") @set:PropertyName("x") var x: Float = 0f,
    @get:PropertyName("y") @set:PropertyName("y") var y: Float = 0f,
    @get:PropertyName("colSlotOffset") @set:PropertyName("colSlotOffset") var colSlotOffset: Float = 0f,
    @get:PropertyName("lockedGenRow") @set:PropertyName("lockedGenRow") var lockedGenRow: Int = -1
)

/**
 * Custom bus shelf height and elbow routing for a family union bus line.
 * @param busId The primary person ID or union key representing this parental union.
 * @param yBus Legacy vertical pixel Y level of the horizontal sibling distribution shelf.
 * @param dropX Optional horizontal X offset for custom elbow routing.
 * @param offsetDp Density-independent vertical offset (in dp) relative to the default safe bus lane.
 */
@IgnoreExtraProperties
data class CustomBusOffset(
    @get:PropertyName("busId") @set:PropertyName("busId") var busId: String = "",
    @get:PropertyName("yBus") @set:PropertyName("yBus") var yBus: Float = 0f,
    @get:PropertyName("dropX") @set:PropertyName("dropX") var dropX: Float? = null,
    @get:PropertyName("offsetDp") @set:PropertyName("offsetDp") var offsetDp: Float? = null
)

/**
 * Top-level custom layout configuration persisted in Cloud Firestore.
 * Single source of truth for customized card placements and line bends.
 */
@IgnoreExtraProperties
data class CustomTreeLayout(
    @get:PropertyName("treeId") @set:PropertyName("treeId") var treeId: String = "",
    @get:PropertyName("nodePositions") @set:PropertyName("nodePositions") var nodePositions: Map<String, CustomNodePosition> = emptyMap(),
    @get:PropertyName("busOffsets") @set:PropertyName("busOffsets") var busOffsets: Map<String, CustomBusOffset> = emptyMap(),
    @get:PropertyName("updatedAt") @set:PropertyName("updatedAt") var updatedAt: Long = System.currentTimeMillis()
) {
    /**
     * Converts layout data into explicit Firestore field maps so Kotlin camelCase names like
     * `yBus` and `offsetDp` are never mangled or reset to 0 on save/load.
     */
    fun toFirestoreMap(): Map<String, Any> {
        val cleanBuses = sanitize(this).busOffsets
        val encodedNodes = linkedMapOf<String, Map<String, Any>>()
        nodePositions.forEach { (k, pos) ->
            encodedNodes[k] = mapOf(
                "x" to pos.x.toDouble(),
                "y" to pos.y.toDouble(),
                "colSlotOffset" to pos.colSlotOffset.toDouble(),
                "lockedGenRow" to pos.lockedGenRow
            )
        }
        val encodedBuses = linkedMapOf<String, Map<String, Any>>()
        cleanBuses.forEach { (k, bus) ->
            val m = linkedMapOf<String, Any>(
                "busId" to (bus.busId.ifBlank { k }),
                "yBus" to bus.yBus.toDouble()
            )
            bus.dropX?.let { m["dropX"] = it.toDouble() }
            bus.offsetDp?.let { m["offsetDp"] = it.toDouble() }
            encodedBuses[k] = m
        }
        return mapOf(
            "treeId" to treeId,
            "nodePositions" to encodedNodes,
            "busOffsets" to encodedBuses,
            "updatedAt" to updatedAt
        )
    }

    companion object {
        private fun Any?.asFloatOrNull(): Float? = (this as? Number)?.toFloat()
        private fun Any?.asIntOrNull(): Int? = (this as? Number)?.toInt()

        /**
         * Drops corrupted legacy entries where Firestore JavaBean reflection previously saved `ybus`
         * and reloaded `yBus = 0f` without an `offsetDp`.
         */
        fun sanitize(layout: CustomTreeLayout): CustomTreeLayout {
            val validBuses = layout.busOffsets.filterValues { bus ->
                bus.offsetDp != null || bus.yBus > 1f
            }
            return if (validBuses.size == layout.busOffsets.size) {
                layout
            } else {
                layout.copy(busOffsets = validBuses)
            }
        }

        fun fromFirestoreMap(treeId: String, raw: Map<String, Any?>?): CustomTreeLayout? {
            if (raw == null) return null
            val resolvedTreeId = (raw["treeId"] as? String)?.takeIf { it.isNotBlank() } ?: treeId
            val updatedAt = (raw["updatedAt"] as? Number)?.toLong() ?: System.currentTimeMillis()

            val nodesMap = linkedMapOf<String, CustomNodePosition>()
            val rawNodes = raw["nodePositions"] as? Map<*, *>
            rawNodes?.forEach { (kObj, vObj) ->
                val key = kObj as? String ?: return@forEach
                val m = vObj as? Map<*, *> ?: return@forEach
                nodesMap[key] = CustomNodePosition(
                    x = m["x"].asFloatOrNull() ?: 0f,
                    y = m["y"].asFloatOrNull() ?: 0f,
                    colSlotOffset = (m["colSlotOffset"] ?: m["colslotoffset"]).asFloatOrNull() ?: 0f,
                    lockedGenRow = (m["lockedGenRow"] ?: m["lockedgenrow"]).asIntOrNull() ?: -1
                )
            }

            val busesMap = linkedMapOf<String, CustomBusOffset>()
            val rawBuses = raw["busOffsets"] as? Map<*, *>
            rawBuses?.forEach { (kObj, vObj) ->
                val key = kObj as? String ?: return@forEach
                val m = vObj as? Map<*, *> ?: return@forEach
                val busId = (m["busId"] ?: m["busid"]) as? String ?: key
                val yBus = (m["yBus"] ?: m["ybus"]).asFloatOrNull() ?: 0f
                val dropX = (m["dropX"] ?: m["dropx"]).asFloatOrNull()
                val offsetDp = (m["offsetDp"] ?: m["offsetdp"]).asFloatOrNull()
                // Auto-heal legacy corrupted `yBus = 0f` entries
                if (offsetDp != null || yBus > 1f) {
                    busesMap[key] = CustomBusOffset(
                        busId = busId,
                        yBus = yBus,
                        dropX = dropX,
                        offsetDp = offsetDp
                    )
                }
            }

            return CustomTreeLayout(
                treeId = resolvedTreeId,
                nodePositions = nodesMap,
                busOffsets = busesMap,
                updatedAt = updatedAt
            )
        }
    }
}

/**
 * Step-by-step layout history actions recorded for atomic 1-step Undo operations.
 */
sealed class LayoutHistoryAction {
    data class MoveNode(
        val personId: String,
        val spouseId: String?,
        val prevX: Float,
        val prevY: Float,
        val newX: Float,
        val newY: Float,
        val prevSpouseX: Float? = null,
        val prevSpouseY: Float? = null,
        val newSpouseX: Float? = null,
        val newSpouseY: Float? = null
    ) : LayoutHistoryAction()

    data class BendLine(
        val busId: String,
        val prevYBus: Float,
        val newYBus: Float,
        val prevDropX: Float? = null,
        val newDropX: Float? = null,
        val prevOffsetDp: Float? = null,
        val newOffsetDp: Float? = null
    ) : LayoutHistoryAction()
}
