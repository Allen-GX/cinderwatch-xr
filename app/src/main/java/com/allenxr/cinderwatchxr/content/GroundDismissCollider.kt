package com.allenxr.cinderwatchxr.content

import com.pico.spatial.core.ecs.CollisionComponent
import com.pico.spatial.core.ecs.Entity
import com.pico.spatial.core.ecs.InteractableComponent
import com.pico.spatial.core.ecs.TransformComponent
import com.pico.spatial.core.ecs.resource.PhysicsMaterialResource
import com.pico.spatial.core.ecs.resource.ShapeResource
import com.pico.spatial.core.math.Vector3

/**
 * Invisible diorama ground-plane collider (no hover highlight) so tapping any empty area
 * of the map cleanly dismisses the floating pad build/upgrade menu and map dropdown.
 */
internal fun createGroundDismissCollider(biomeKey: String): Entity = Entity().apply {
    setName("ground_dismiss_$biomeKey")
    components.set(TransformComponent().apply { setPosition(Vector3(0f, -0.45f, 0f)) })
    components.set(
        CollisionComponent(
            collisionShape = listOf(ShapeResource.createBox(Vector3(36f, 0.9f, 36f))),
            physicsMaterial = PhysicsMaterialResource(),
        )
    )
    components.set(InteractableComponent())
}
