package com.skyislands.mounts;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.AnimationSlot;
import com.hypixel.hytale.server.core.entity.AnimationUtils;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/** Plays one of the animation sets of the mount's model: FlyIdle, Fly, Boost, Drift, Tired. Call and Home are short ones. */
final class MountPictures {

    private MountPictures() {
    }

    static void play(Ref<EntityStore> mount, String set, Store<EntityStore> store) {
        try {
            AnimationUtils.playAnimation(mount, AnimationSlot.Movement, set, true, store);
        } catch (RuntimeException | LinkageError e) {
            // it keeps the one it has
        }
    }
}
