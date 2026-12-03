package net.objecthunter.smegshots.edit;

import java.util.UUID;
import java.util.concurrent.locks.ReentrantLock;

import org.springframework.stereotype.Component;

/** Serializes saves, reverts and discards per asset (striped: unrelated assets rarely share a lock). */
@Component
public class EditLocks {

    private static final int STRIPES = 64;

    private final ReentrantLock[] locks;

    public EditLocks() {
        this.locks = new ReentrantLock[STRIPES];
        for (int i = 0; i < STRIPES; i++) {
            locks[i] = new ReentrantLock();
        }
    }

    public ReentrantLock of(final UUID assetId) {
        return locks[Math.floorMod(assetId.hashCode(), STRIPES)];
    }
}
